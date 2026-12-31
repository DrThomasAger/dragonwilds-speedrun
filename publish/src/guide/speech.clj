(ns guide.speech
  "Feature 3 of the public guide, the Narration Audio.

  Speaks the script of each post, publish/build/script/SLUG.edn, and writes
    speedrunning-guide/audio/SLUG.mp3      the narration of the post
    publish/build/timing/SLUG.edn  {:slug :voice :duration :utterances}, each utterance with
                                   its :id and its :start and :end in seconds inside the MP3
    publish/build/media.edn        the :mp3 entry of the post, {:path :bytes :seconds}

  The environment chooses who speaks.
    Without GUIDE_TTS_URL, piper speaks with the voice of publish/voice.edn. The two files of
      that voice are fetched into the scratch folder when they are missing, and one piper
      process speaks all the new utterances of a post, so the model is loaded once for a post.
      GUIDE_PIPER names the piper command when it is not on the PATH.
    With GUIDE_TTS_URL set, each utterance is posted to ADDRESS/v1/audio/speech as JSON,
      {model, input, response_format pcm, seed 1717}, and the answer is 16 bit mono PCM at
      24000 Hz. That is how Breeze TTS 2 on Ganesha answers. GUIDE_TTS_MODEL names the model,
      tts-1 without it, and GUIDE_TTS_VOICE adds a voice to the request.

  One utterance gives one WAV in publish/build/speech. Its name is the hash of the words the
  voice is given, which are its :say in the spellings of the voice, and of the voice. So an
  utterance that was spoken once is never spoken again, in this run or a later one, and an
  utterance that several posts share is spoken by the first of them.

  The audio of a post is its utterances in order, with 0.35 seconds of silence between two
  utterances and 0.8 seconds after a heading. ffmpeg brings its loudness to -19 LUFS with one
  gain for the whole post, holds every sample under -2 dBFS, and writes MP3, mono, 22050 Hz,
  32 kbit/s, with the title, the author, the series as the album and the number of the post
  as the track. The stage then measures the MP3 it wrote and writes it once more when it is
  more than a tenth off. The times of the timing file are counted from the samples written.

  A post whose script, voice and tags have the hash of the last run, and whose files are
  there, is left alone. The audio and the timing of a post that is gone are taken away.

  The run speaks three posts at a time and then writes three at a time. It prints one line
  for each step of each post, so a long run is followed in its log.

  The contract is publish/Contract.smile and the prompt of this feature is
  publish/prompts/03 Narration Audio.smile. It runs as bb guide:speech."
  (:require [babashka.fs :as fs]
            [babashka.http-client :as http]
            [cheshire.core :as json]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [guide.common :as common]))

(def pause-seconds
  "The silence between two utterances."
  0.35)

(def heading-pause-seconds
  "The silence after a heading."
  0.8)

(def loudness
  "The loudness of each post, in LUFS."
  -19.0)

(def loudness-margin
  "How far from that loudness a written MP3 may measure before it is written once more."
  0.1)

(def ceiling
  "The level no sample passes once the gain is applied, in dBFS. It leaves room for what an
  MP3 at this bit rate adds to the highest samples."
  -2.0)

(def mp3-rate 22050)
(def mp3-bit-rate 32000)

(def posts-at-a-time
  "How many posts are spoken at once, and how many are written at once."
  3)

(def seed
  "The seed every request to the HTTP engine carries, so a run can be made again."
  1717)

(def pcm-rate
  "The samples a second of what the HTTP engine answers."
  24000)

(def ^:dynamic *voice-file*
  "The voice of the guide, publish/voice.edn. A test binds it to a voice of its own."
  common/voice-file)

(def ^:private own-file
  "This file. A change in it makes every MP3 again, from the WAVs already spoken."
  *file*)

(def ^:private half-hour (* 30 60 1000))
(def ^:private an-hour (* 60 60 1000))

(defn- stop
  "Ends the run with one sentence."
  [& words]
  (throw (ex-info (apply str words) {:stop true})))

(def ^:private line-gate (Object.))

(defn- tell
  "Prints one line at once, so the lines of posts that are made together stay whole."
  [& words]
  (locking line-gate
    (println (apply str words))
    (flush)))

(defn- last-words
  "The last lines a command printed, for the sentence of a stop."
  [text]
  (str/join " " (take-last 3 (remove str/blank? (str/split-lines (str text))))))

;; ---------------------------------------------------------------------------------------
;; Who speaks

(defn read-voice
  "The voice in a voice file, checked: its name, its licence, its credit line, the files to
  fetch with their bytes and SHA-256, the options piper is given and the spellings."
  [file]
  (let [voice (common/read-edn file)
        told  (fn [& words] (apply stop (str file) ": " words))]
    (when-not (map? voice)
      (told "the voice file is not there or holds no map. Without GUIDE_TTS_URL the narration is spoken by the piper voice it names."))
    (doseq [k [:voice :licence :credit-line]]
      (when (str/blank? (str (get voice k)))
        (told "the voice file has no " k ".")))
    (when-not (and (seq (:files voice))
                   (every? (fn [{:keys [name address bytes sha256]}]
                             (and (string? name) (string? address) (pos-int? bytes)
                                  (string? sha256) (re-matches #"[0-9a-f]{64}" sha256)))
                           (:files voice)))
      (told "each of :files needs :name, :address, :bytes and :sha256."))
    (when-not (= 1 (count (filter #(str/ends-with? (:name %) ".onnx") (:files voice))))
      (told ":files names one model, a file whose name ends in .onnx."))
    (when-not (every? string? (:options voice))
      (told ":options is a vector of the words piper is given."))
    (doseq [[written given] (:spellings voice)]
      (when (or (not (string? written)) (str/blank? written) (not (string? given)) (str/blank? given)
                (re-find #"[^\p{IsLatin} '-]" given))
        (told "the spelling of " (pr-str written) " is " (pr-str given)
              ", where a spelling holds letters, spaces, hyphens and apostrophes alone.")))
    voice))

(defn speaker
  "Who speaks in this run, chosen by the environment. getenv gives the value of a variable,
  and a test gives a map in its place. :name is what the timing files name as the voice, and
  :key is everything that changes the sound, which names each WAV together with its words."
  ([] (speaker (fn [variable] (System/getenv variable))))
  ([getenv]
   (let [value (fn [variable] (some-> (getenv variable) str str/trim not-empty))]
     (if-let [address (value "GUIDE_TTS_URL")]
       (let [model (or (value "GUIDE_TTS_MODEL") "tts-1")
             voice (value "GUIDE_TTS_VOICE")]
         {:engine  :http
          :name    (str model (when voice (str " " voice)))
          :address (str/replace address #"/+$" "")
          :model   model
          :voice   voice
          :key     {:engine "http" :model model :voice voice :seed seed}})
       (let [voice (read-voice *voice-file*)
             model (first (filter #(str/ends-with? (:name %) ".onnx") (:files voice)))]
         {:engine    :piper
          :name      (:voice voice)
          :command   (or (value "GUIDE_PIPER") "piper")
          :files     (:files voice)
          :options   (vec (:options voice))
          :spellings (:spellings voice)
          :credit    (:credit-line voice)
          :key       {:engine "piper" :voice (:voice voice) :model (:sha256 model) :options (vec (:options voice))}})))))

(def ^:private spelling-patterns
  "The spellings of a voice, longest word first, each as the pattern that finds the word
  standing whole and what the voice is given in its place."
  (memoize
   (fn [spellings]
     (mapv (fn [[written given]]
             [(re-pattern (str "(?<![\\p{L}\\d])" (java.util.regex.Pattern/quote written) "(?![\\p{L}\\d])")) given])
           (sort-by (juxt (comp - count key) key) spellings)))))

(defn given
  "The words a speaker is given for what an utterance says. They are its :say, with each
  word the voice has a spelling of its own for written in that spelling."
  [speaker say]
  (reduce (fn [words [pattern spelling]]
            (str/replace words pattern (java.util.regex.Matcher/quoteReplacement spelling)))
          say
          (spelling-patterns (or (:spellings speaker) {}))))

(defn wav-name
  "The name of the WAV of some words given to a speaker, the hash of the words and the voice."
  [speaker words]
  (common/hash-of [words (:key speaker)]))

(defn wav-file
  "Where the WAV of that name is kept, in publish/build/speech."
  [wav]
  (common/build-path "speech" (str wav ".wav")))

;; ---------------------------------------------------------------------------------------
;; WAV files

(defn- text-at [^bytes bytes at]
  (String. bytes (int at) 4 "ISO-8859-1"))

(defn- int-at [^bytes bytes at]
  (.getInt (.order (java.nio.ByteBuffer/wrap bytes) java.nio.ByteOrder/LITTLE_ENDIAN) (int at)))

(defn- short-at [^bytes bytes at]
  (long (.getShort (.order (java.nio.ByteBuffer/wrap bytes) java.nio.ByteOrder/LITTLE_ENDIAN) (int at))))

(defn wav-of
  "The sound in the bytes of a WAV file, {:rate :channels :bits :data}, :data being the
  bytes of its samples. file is named when the bytes are no WAV of whole PCM samples."
  [^bytes bytes file]
  (let [length (alength bytes)]
    (when-not (and (>= length 12) (= "RIFF" (text-at bytes 0)) (= "WAVE" (text-at bytes 8)))
      (stop file " is no WAV file."))
    (loop [at 12, form nil]
      (when (> (+ at 8) length)
        (stop file " is a WAV file without samples."))
      (let [id   (text-at bytes at)
            size (int-at bytes (+ at 4))
            body (+ at 8)
            ;; a WAV written to a stream can name a size it did not know, 0 or all ones
            held (if (or (neg? size) (> (+ body size) length)) (- length body) size)]
        (case id
          "fmt " (recur (+ body held (bit-and held 1))
                        {:coding   (short-at bytes body)
                         :channels (short-at bytes (+ body 2))
                         :rate     (int-at bytes (+ body 4))
                         :bits     (short-at bytes (+ body 14))})
          "data" (let [frame (* (quot (:bits form 0) 8) (:channels form 0))
                       held  (if (and (zero? size) (< (+ body 1) length)) (- length body) held)]
                   (when-not (and form (= 1 (:coding form)) (pos? frame))
                     (stop file " is a WAV file of another kind than plain PCM."))
                   (-> (dissoc form :coding)
                       (assoc :data (java.util.Arrays/copyOfRange bytes (int body) (int (+ body (* frame (quot held frame))))))))
          (recur (+ body held (bit-and held 1)) form))))))

(defn read-wav
  "The sound in a WAV file, {:rate :channels :bits :data}."
  [file]
  (wav-of (fs/read-all-bytes file) (str file)))

(defn- wav-header
  "The 44 bytes that open a WAV file of 16 bit mono PCM."
  ^bytes [rate data-bytes]
  (let [buffer (.order (java.nio.ByteBuffer/allocate 44) java.nio.ByteOrder/LITTLE_ENDIAN)]
    (doto buffer
      (.put (.getBytes "RIFF" "ISO-8859-1"))
      (.putInt (int (+ 36 data-bytes)))
      (.put (.getBytes "WAVEfmt " "ISO-8859-1"))
      (.putInt (int 16))
      (.putShort (short 1))
      (.putShort (short 1))
      (.putInt (int rate))
      (.putInt (int (* 2 rate)))
      (.putShort (short 2))
      (.putShort (short 16))
      (.put (.getBytes "data" "ISO-8859-1"))
      (.putInt (int data-bytes)))
    (.array buffer)))

(defn- put-in-place!
  "Moves a finished file onto its name in one step, so a reader sees a whole file or none."
  [part file]
  (try
    (fs/move part file {:replace-existing true :atomic-move true})
    (catch Exception _
      (fs/move part file {:replace-existing true}))))

(defn- part-of
  "A name beside a file for the file while it is written, one for each process and thread."
  [file]
  (str file ".part-" (.pid (java.lang.ProcessHandle/current)) "-" (.getId (Thread/currentThread))))

(defn write-wav!
  "Writes pieces of 16 bit mono PCM, each a byte array, as one WAV file."
  [file rate pieces]
  (let [part (part-of file)]
    (fs/create-dirs (fs/parent file))
    (with-open [out (io/output-stream part)]
      (.write out (wav-header rate (reduce + (map #(alength ^bytes %) pieces))))
      (doseq [piece pieces]
        (.write out ^bytes piece)))
    (put-in-place! part (str file))
    (str file)))

(defn- keep-wav!
  "Keeps a WAV another program wrote under its name in publish/build/speech, once it is
  seen to hold 16 bit mono PCM samples."
  [from wav words]
  (let [{:keys [channels bits data]} (read-wav from)
        file (wav-file wav)
        part (part-of file)]
    (when-not (and (= 1 channels) (= 16 bits) (pos? (alength ^bytes data)))
      (stop "The voice gave no 16 bit mono sound for " (pr-str words) "."))
    (fs/create-dirs (fs/parent file))
    (fs/copy from part {:replace-existing true})
    (put-in-place! part file)))

;; ---------------------------------------------------------------------------------------
;; The voice of piper, fetched when it is missing

(def ^:dynamic *voice-dir*
  "A folder for the files of the voice in place of the one in the scratch folder, for a test."
  nil)

(defn voice-dir
  "Where the files of the voice are kept, outside the repository, in the scratch folder."
  []
  (or *voice-dir* (str (fs/path (common/scratch-dir) "voice"))))

(defn fetch!
  "The location of one file of the voice. A file that is missing, or has another size than
  the voice file names, is fetched with curl and kept only when its bytes and its SHA-256
  are the ones the voice file names."
  [{:keys [name address bytes sha256]}]
  (let [file (str (fs/path (voice-dir) name))]
    (when-not (and (fs/exists? file) (= bytes (fs/size file)))
      (let [part (part-of file)]
        (fs/create-dirs (voice-dir))
        (try
          (let [answer (common/run-command ["curl" "--silent" "--show-error" "--fail" "--location"
                                            "--retry" "3" "--output" part address]
                                           {:timeout half-hour})]
            (when-not (zero? (:exit answer))
              (stop "The voice file " name " could not be fetched from " address ": " (last-words (:err answer))))
            (when-not (and (= bytes (fs/size part)) (= sha256 (common/file-hash part)))
              (stop "What was fetched from " address " is not the " name " the voice file names, "
                    bytes " bytes with the SHA-256 " sha256 ". It was not kept."))
            (put-in-place! part file)
            (tell "fetched " name ", " bytes " bytes, into " (voice-dir)))
          (finally
            (fs/delete-if-exists part)))))
    file))

;; ---------------------------------------------------------------------------------------
;; Speaking

(defn- work-dir
  "A new folder in the scratch folder for the files of one step."
  [prefix]
  (let [parent (str (fs/path (common/scratch-dir) "speech"))]
    (fs/create-dirs parent)
    (str (fs/create-temp-dir {:dir parent :prefix prefix}))))

(defn- piper-speak!
  "Speaks pieces, each {:wav :words}, with one piper process, which loads the model once and
  writes one WAV for each line it is given, named by a clock that only rises."
  [speaker pieces]
  (let [[model config] (map fetch! (sort-by #(str/ends-with? (:name %) ".json") (:files speaker)))
        work  (work-dir "piper-")
        lines (str (fs/path work "lines.txt"))
        out   (str (fs/path work "wav"))]
    (try
      (common/write-text! lines (str (str/join "\n" (map :words pieces)) "\n"))
      (let [answer (common/run-command (concat [(:command speaker) "-m" model "-c" config "-i" lines "-d" out]
                                               (:options speaker))
                                       {:timeout an-hour})
            made   (when (fs/exists? out)
                     (sort-by #(parse-long (fs/strip-ext (fs/file-name %))) (fs/glob out "*.wav")))]
        (when (= 127 (:exit answer))
          (stop "The command " (:command speaker) " is not installed: " (:err answer)
                " Install it with pip install piper-tts, name it with GUIDE_PIPER, or set GUIDE_TTS_URL."))
        (when-not (zero? (:exit answer))
          (stop "piper ended with " (:exit answer) ": " (last-words (:err answer))))
        (when-not (= (count pieces) (count made))
          (stop "piper was given " (count pieces) " lines and wrote " (count made) " WAV files."))
        (doseq [[piece wav] (map vector pieces made)]
          (keep-wav! wav (:wav piece) (:words piece))))
      (finally
        (fs/delete-tree work)))))

(defn- http-speak!
  "Speaks pieces, each {:wav :words}, by posting each to the engine at the address of the
  speaker. The answer is 16 bit mono PCM at 24000 Hz, or a WAV file, which says its own rate."
  [speaker pieces]
  (let [address (str (:address speaker) "/v1/audio/speech")]
    (doseq [{:keys [wav words]} pieces]
      (let [request (cond-> (array-map :model (:model speaker) :input words :response_format "pcm" :seed seed)
                      (:voice speaker) (assoc :voice (:voice speaker)))
            answer  (try
                      (http/post address {:headers {"content-type" "application/json"}
                                          :body    (json/generate-string request)
                                          :as      :bytes
                                          :throw   false
                                          :timeout half-hour})
                      (catch Exception e
                        (stop "The engine at " address " did not answer: " (or (ex-message e) (str (class e))))))
            ^bytes body (:body answer)]
        (when-not (= 200 (:status answer))
          (stop "The engine at " address " answered " (:status answer) " for " (pr-str words) "."))
        (let [{:keys [rate channels bits data]}
              (if (and body (> (alength body) 12) (= "RIFF" (text-at body 0)))
                (wav-of body (str "The answer of " address))
                {:rate pcm-rate :channels 1 :bits 16 :data (or body (byte-array 0))})]
          (when-not (and (= 1 channels) (= 16 bits) (pos? (alength ^bytes data)) (even? (alength ^bytes data)))
            (stop "The engine at " address " gave no 16 bit mono sound for " (pr-str words) "."))
          (write-wav! (wav-file wav) rate [data]))))))

(defn speak!
  "Makes the WAV of each piece, {:wav :words}, in publish/build/speech."
  [speaker pieces]
  (when (seq pieces)
    (doseq [{:keys [words]} pieces]
      (when (or (str/blank? words) (re-find #"[\r\n]" words))
        (stop "An utterance says " (pr-str words) ", where a voice is given one line of words.")))
    (case (:engine speaker)
      :piper (piper-speak! speaker pieces)
      :http  (http-speak! speaker pieces))))

(defn plan
  "Which post speaks which words. Each post is {:utterances [{:wav :words}]}, and spoken?
  says whether a WAV is already kept. Every WAV that is missing is given to the first post
  that says it, under :speaks, so no words are spoken twice."
  [posts spoken?]
  (loop [todo posts, taken #{}, out []]
    (if-let [post (first todo)]
      (let [fresh (->> (:utterances post)
                       (remove #(or (spoken? (:wav %)) (taken (:wav %))))
                       (map #(select-keys % [:wav :words]))
                       distinct
                       vec)]
        (recur (rest todo) (into taken (map :wav fresh)) (conj out (assoc post :speaks fresh))))
      out)))

;; ---------------------------------------------------------------------------------------
;; The audio of one post

(defn- thousandths
  "Seconds to the thousandth."
  [seconds]
  (/ (Math/round (* 1000.0 (double seconds))) 1000.0))

(defn timeline
  "Where each utterance lies in the audio of a post. utterances are {:id :kind :samples} in
  order and rate is their samples a second. Returns the utterances as {:id :start :end} in
  seconds, the samples of silence after each of them under :silences, and the :duration.
  Every time is a count of samples divided by the rate."
  [utterances rate]
  (let [after (fn [kind] (Math/round (* rate (if (= :heading kind) heading-pause-seconds pause-seconds))))]
    (loop [todo utterances, at 0, placed [], silences []]
      (if-let [{:keys [id kind samples]} (first todo)]
        (let [end     (+ at samples)
              silence (if (next todo) (after kind) 0)]
          (recur (rest todo)
                 (+ end silence)
                 (conj placed {:id id :start (thousandths (/ at (double rate))) :end (thousandths (/ end (double rate)))})
                 (conj silences silence)))
        {:utterances placed
         :silences   silences
         :samples    at
         :duration   (thousandths (/ at (double rate)))}))))

(defn- assemble!
  "Writes the utterances of a post, each with its WAV, as one WAV file with the silences
  between them, and returns the timeline with the :rate of the samples."
  [post file]
  (let [sounds (mapv (fn [{:keys [wav words]}]
                       (let [from (wav-file wav)]
                         (when-not (fs/exists? from)
                           (stop "The WAV of " (pr-str words) " is not in publish/build/speech."))
                         (read-wav from)))
                     (:utterances post))
        rate   (:rate (first sounds))]
    (when (empty? sounds)
      (stop "The script of post " (:slug post) " holds no utterance."))
    (when-not (every? #(and (= rate (:rate %)) (= 1 (:channels %)) (= 16 (:bits %))) sounds)
      (stop "The WAV files of post " (:slug post) " are not all 16 bit mono at " rate " Hz."))
    (let [lined (timeline (map (fn [utterance sound]
                                 (assoc utterance :samples (quot (alength ^bytes (:data sound)) 2)))
                               (:utterances post) sounds)
                          rate)]
      (write-wav! file rate (mapcat (fn [sound silence] [(:data sound) (byte-array (* 2 silence))])
                                    sounds (:silences lined)))
      (assoc lined :rate rate))))

(defn measure
  "The loudness of an audio file in LUFS and its highest true peak in dBFS, as the ebur128
  filter of ffmpeg measures them, {:lufs :peak}. A file too quiet or too short to measure
  gives nil for either."
  [file]
  (let [answer  (common/run-command ["ffmpeg" "-hide_banner" "-nostdin" "-i" (str file)
                                     "-af" "ebur128=peak=true" "-f" "null" "-"])
        summary (last (str/split (str (:err answer)) #"Summary:"))
        number  (fn [pattern] (some-> (re-find pattern summary) second parse-double))
        lufs    (number #"I:\s+(-?\d+(?:\.\d+)?) LUFS")]
    (when-not (zero? (:exit answer))
      (stop "ffmpeg could not measure " file ": " (last-words (:err answer))))
    ;; -70 LUFS is where the filter stops counting, which it gives for silence
    {:lufs (when (and lufs (> lufs -69.0)) lufs)
     :peak (number #"Peak:\s+(-?\d+(?:\.\d+)?) dBFS")}))

(defn probe
  "What ffprobe says of an audio file, {:codec :channels :rate :bit-rate :seconds :tags}."
  [file]
  (let [answer (common/run-command ["ffprobe" "-v" "error" "-of" "json" "-show_entries"
                                    "stream=codec_name,channels,sample_rate:format=duration,bit_rate:format_tags"
                                    (str file)])
        told   (when (zero? (:exit answer)) (json/parse-string (:out answer) true))
        stream (first (:streams told))]
    (when-not stream
      (stop "ffprobe could not read " file ": " (last-words (:err answer))))
    {:codec    (:codec_name stream)
     :channels (:channels stream)
     :rate     (some-> (:sample_rate stream) parse-long)
     :bit-rate (some-> (:bit_rate (:format told)) parse-long)
     :seconds  (some-> (:duration (:format told)) parse-double)
     :tags     (into {} (map (fn [[k v]] [(keyword (str/lower-case (name k))) v])) (:tags (:format told)))}))

(defn- encode!
  "Writes a WAV file as the MP3 of a post, with one gain in decibels for all of it."
  [wav mp3 gain tags]
  (let [part   (part-of mp3)
        filter (str "aresample=" mp3-rate
                    ",volume=" (format "%.2f" (double gain)) "dB"
                    ",alimiter=level_in=1:level_out=1:limit=" (format "%.6f" (Math/pow 10.0 (/ ceiling 20.0)))
                    ":attack=5:release=50:level=false:latency=true")
        _      (fs/create-dirs (fs/parent mp3))
        answer (common/run-command (concat ["ffmpeg" "-hide_banner" "-nostdin" "-loglevel" "error" "-y"
                                            "-i" (str wav) "-af" filter
                                            "-ac" "1" "-ar" (str mp3-rate)
                                            "-c:a" "libmp3lame" "-b:a" (str mp3-bit-rate)
                                            "-map_metadata" "-1" "-id3v2_version" "3"]
                                           (mapcat (fn [[k v]] ["-metadata" (str (name k) "=" v)]) tags)
                                           ["-f" "mp3" part]))]
    (when-not (zero? (:exit answer))
      (fs/delete-if-exists part)
      (stop "ffmpeg could not write " mp3 ": " (last-words (:err answer))))
    (put-in-place! part (str mp3))))

(defn- minutes [seconds]
  (format "%.1f" (/ seconds 60.0)))

(defn megabytes
  "A number of bytes in megabytes of 1024 by 1024 bytes."
  [bytes]
  (/ bytes 1048576.0))

(defn- write-post!
  "Makes the MP3, the timing and the media entry of one post from WAVs that are all kept,
  and remembers the hash of what it was made from."
  [speaker {:keys [n slug tags hash] :as post}]
  (let [work (work-dir "post-")
        wav  (str (fs/path work "post.wav"))
        mp3  (common/public-path (common/public-rel :mp3 slug))]
    (try
      (let [lined (assemble! post wav)
            heard (:lufs (measure wav))
            gain  (if heard (- loudness heard) 0.0)]
        (fs/create-dirs (fs/parent mp3))
        (encode! wav mp3 gain tags)
        (let [first-try (:lufs (measure mp3))
              off       (if first-try (- loudness first-try) 0.0)
              ;; a thousandth more, since a measure is given to the tenth
              final     (if (> (Math/abs (double off)) (+ loudness-margin 0.001))
                          (do (encode! wav mp3 (+ gain off) tags)
                              (:lufs (measure mp3)))
                          first-try)]
          (common/write-edn! (common/timing-file slug)
                             {:slug slug :voice (:name speaker) :duration (:duration lined)
                              :utterances (:utterances lined)})
          (common/merge-media! slug {:mp3 {:path    (common/public-rel :mp3 slug)
                                           :bytes   (fs/size mp3)
                                           :seconds (:duration lined)}})
          (common/remember! :speech slug hash)
          (tell "post " (format "%02d" n) " " slug ": wrote " (common/public-rel :mp3 slug) ", "
                (minutes (:duration lined)) " minutes, " (format "%.2f" (megabytes (fs/size mp3))) " MB, "
                (if final (str final " LUFS") "too quiet to measure"))
          {:slug slug :seconds (:duration lined) :bytes (fs/size mp3) :lufs final}))
      (finally
        (fs/delete-tree work)))))

;; ---------------------------------------------------------------------------------------
;; The whole series

(defn- at-a-time
  "Calls f on each item, n of them at once, and returns what it gave in the order of the
  items. After a failure no further item is begun, and the first failure is thrown."
  [n f items]
  (let [items   (vec items)
        taken   (atom -1)
        results (atom {})
        failed  (atom false)
        worker  (fn []
                  (loop []
                    (let [i (swap! taken inc)]
                      (when (and (not @failed) (< i (count items)))
                        (swap! results assoc i (try {:value (f (items i))}
                                                    (catch Throwable e
                                                      (reset! failed true)
                                                      {:error e})))
                        (recur)))))
        workers (doall (repeatedly (min n (count items)) #(future (worker))))]
    (run! deref workers)
    (when-let [failure (some :error (map @results (range (count items))))]
      (throw failure))
    (mapv #(:value (@results %)) (range (count items)))))

(defn- wanted
  "What the audio of one post is made from: its number, its slug, its tags, its utterances,
  each with the words the speaker is given and the name of their WAV, and the hash of all
  of that with the voice and this file."
  [speaker code site post script]
  (let [utterances (mapv (fn [{:keys [id kind say]}]
                           (let [words (given speaker (str say))]
                             {:id id :kind kind :words words :wav (wav-name speaker words)}))
                         (:utterances script))
        tags       (cond-> (array-map :title (:title post)
                                      :artist (:author site)
                                      :album (:series site)
                                      :track (str (inc (:n post))))
                     (:credit speaker) (assoc :comment (:credit speaker)))]
    {:n          (:n post)
     :slug       (:slug post)
     :tags       tags
     :utterances utterances
     :hash       (common/hash-of [code (:key speaker) (vec tags) (mapv (juxt :id :kind :words) utterances)
                                  [pause-seconds heading-pause-seconds loudness ceiling mp3-rate mp3-bit-rate]])}))

(defn- made?
  "True when the files of a post are there and are the ones the last run remembered."
  [{:keys [slug hash]}]
  (let [mp3 (common/public-path (common/public-rel :mp3 slug))]
    (and (common/unchanged? :speech slug hash)
         (fs/exists? mp3)
         (fs/exists? (common/timing-file slug))
         (= (fs/size mp3) (get-in (common/media) [slug :mp3 :bytes])))))

(defn- take-away-gone!
  "Takes away the audio, the timing and the media entry of every post that is gone, and
  returns how many it found."
  [slugs]
  (let [named (fn [folder ending]
                (when (fs/exists? folder)
                  (for [file (fs/glob folder (str "*" ending))
                        :let [slug (str/replace (fs/file-name file) (re-pattern (str (java.util.regex.Pattern/quote ending) "$")) "")]
                        :when (not (slugs slug))]
                    [slug file])))
        gone  (concat (named (common/public-path "audio") ".mp3")
                      (named (common/build-path "timing") ".edn"))]
    (doseq [[_ file] gone]
      (fs/delete-if-exists file))
    (doseq [slug (distinct (concat (map first gone)
                                   (for [[slug entry] (common/media) :when (and (:mp3 entry) (not (slugs slug)))] slug)))]
      (common/merge-media! slug {:mp3 nil}))
    (count (distinct (map first gone)))))

(defn tally
  "The numbers bb guide:speech prints, counted from the files of the posts of a manifest:
  the MP3 files there are, their seconds of audio and their bytes."
  [manifest]
  (let [found (for [post (:posts manifest)
                    :let [mp3 (common/public-path (common/public-rel :mp3 (:slug post)))]
                    :when (fs/exists? mp3)]
                {:bytes   (fs/size mp3)
                 :seconds (or (:duration (common/read-edn (common/timing-file (:slug post)))) 0.0)})]
    {:files   (count found)
     :seconds (reduce + 0.0 (map :seconds found))
     :bytes   (reduce + 0 (map :bytes found))}))

(defn make!
  "The stage. Speaks what no earlier run spoke, three posts at a time, then writes the MP3,
  the timing and the media entry of each post whose script, voice or tags changed, three at
  a time. opts may hold :speaker, for a test. Returns the manifest and what it did."
  ([] (make! {}))
  ([opts]
   (let [manifest (common/manifest)
         speaker  (or (:speaker opts) (speaker))
         code     (common/hash-of (common/read-text own-file))
         posts    (mapv (fn [post]
                          (wanted speaker code (:site manifest) post
                                  (or (common/read-edn (common/script-file (:slug post)))
                                      (stop "publish/build/script/" (:slug post) ".edn is not written yet. Run bb guide:script first."))))
                        (:posts manifest))
         todo     (vec (remove made? posts))
         planned  (plan todo #(fs/exists? (wav-file %)))
         speaking (filterv (comp seq :speaks) planned)]
     (tell "voice " (:name speaker) ", spoken by " (name (:engine speaker))
           (when (= :http (:engine speaker)) (str " at " (:address speaker))))
     (when (and (= :http (:engine speaker)) (seq todo))
       (tell "publish/voice.edn credits the piper voice. A guide spoken by this engine needs the credit line of its own voice there."))
     (tell "posts " (count posts) ": " (count todo) " to make, " (- (count posts) (count todo)) " unchanged since the last run")
     (when (and (= :piper (:engine speaker)) (seq speaking))
       (run! fetch! (:files speaker)))
     (at-a-time posts-at-a-time
                (fn [{:keys [n slug speaks utterances]}]
                  (let [began (System/currentTimeMillis)]
                    (tell "post " (format "%02d" n) " " slug ": speaks " (count speaks) " of its " (count utterances) " utterances")
                    (speak! speaker speaks)
                    (tell "post " (format "%02d" n) " " slug ": spoken in " (quot (- (System/currentTimeMillis) began) 1000) " seconds")))
                speaking)
     (let [written (at-a-time posts-at-a-time #(write-post! speaker %) todo)
           gone    (take-away-gone! (set (map :slug posts)))]
       {:manifest   manifest
        :speaker    speaker
        :made       (count todo)
        :kept       (- (count posts) (count todo))
        :gone       gone
        :utterances (reduce + (map (comp count :utterances) todo))
        :spoken     (reduce + (map (comp count :speaks) planned))
        :written    written}))))

(defn- report
  [{:keys [manifest made kept gone utterances spoken]}]
  (let [{:keys [files seconds bytes]} (tally manifest)]
    (println (str "posts " (count (:posts manifest)) ", made " made ", unchanged since the last run " kept
                  (when (pos? gone) (str ", and the audio of " gone " posts that are gone taken away"))))
    (println (str "utterances of the posts made " utterances ", spoken in this run " spoken
                  ", every other taken from publish/build/speech"))
    (println (str "MP3 files " files ", hours of audio " (format "%.2f" (/ seconds 3600.0))
                  ", megabytes " (format "%.1f" (megabytes bytes))))))

(defn -main
  "bb guide:speech."
  [& _]
  (try
    (report (make!))
    (catch clojure.lang.ExceptionInfo e
      (if (:stop (ex-data e))
        (do (binding [*out* *err*] (println (ex-message e)))
            (System/exit 1))
        (throw e)))))
