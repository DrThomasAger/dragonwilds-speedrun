(ns guide.speech-test
  "Tests of the Narration Audio.

  The centre of them is the proof over all 34 posts: each has its MP3, mono at 22050 Hz and
  at -19 LUFS, and a timing whose utterances are those of its script, rise without overlap
  and end where the file ends. The tests before it give the stage two small posts of
  delightful words in a folder of their own. A small engine written here answers every
  request with a known tone, so the place of every sound in the MP3 is known beforehand, and
  a stand-in for piper shows that one process speaks a whole post. Tests that write use a
  folder of their own inside the scratch folder and take it away again."
  (:require [babashka.fs :as fs]
            [cheshire.core :as json]
            [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [guide.common :as common]
            [guide.speech :as speech]
            [org.httpkit.server :as server]))

;; ---------------------------------------------------------------------------------------
;; What the tests share

(def ^:private scratch
  (delay (let [parent (common/scratch-dir)]
           (fs/create-dirs parent)
           (str (fs/create-temp-dir {:dir parent :prefix "speech-test-"})))))

(use-fixtures :once
  (fn [tests]
    (tests)
    (when (realized? scratch)
      (fs/delete-tree @scratch))))

(def ^:private bb
  "The Babashka that runs these tests, for the test that starts another."
  (.orElse (.command (.info (java.lang.ProcessHandle/current))) "bb"))

(defn- stopped
  "The sentence of the stop that f ran into, or nil when f ran on."
  [f]
  (try (f) nil
       (catch clojure.lang.ExceptionInfo e
         (when (:stop (ex-data e))
           (ex-message e)))))

(defn- tone-seconds
  "How long the small engine sounds for some words: 0.44 seconds and 0.11 more for each word."
  [words]
  (+ 0.44 (* 0.11 (count (str/split (str/trim words) #"\s+")))))

(def ^:private tone
  "A tone of 440 Hz at a quarter of full scale as 16 bit mono PCM, for seconds at a rate."
  (memoize
   (fn [seconds rate]
     (let [n   (Math/round (* seconds rate))
           out (byte-array (* 2 n))]
       (dotimes [i n]
         (let [v (Math/round (* 8192.0 (Math/sin (/ (* 2.0 Math/PI 440.0 i) rate))))]
           (aset-byte out (* 2 i) (unchecked-byte v))
           (aset-byte out (inc (* 2 i)) (unchecked-byte (bit-shift-right v 8)))))
       out))))

(defn- sample-at
  "The sample of 16 bit PCM at a place, between -32768 and 32767."
  [^bytes pcm i]
  (bit-or (bit-and (aget pcm (* 2 i)) 0xff) (bit-shift-left (aget pcm (inc (* 2 i))) 8)))

(defn- wav-bytes
  "The bytes of a WAV file of 16 bit mono PCM at a rate."
  [rate pcm]
  (let [file (str (fs/path @scratch (str "tone-" (System/nanoTime) ".wav")))]
    (speech/write-wav! file rate [pcm])
    (let [bytes (fs/read-all-bytes file)]
      (fs/delete file)
      bytes)))

(defn- with-engine
  "Starts a small engine on this machine and calls f with its :address, the requests it was
  :asked and the kind of :answer it gives: :pcm, a tone as 16 bit mono PCM at 24000 Hz whose
  length follows the words, :wav, the same tone as a WAV file at 22050 Hz, or :rest, a 503.
  Each answer takes 44 milliseconds, and :busiest is the most requests it held at once."
  [f]
  (let [asked   (atom [])
        answer  (atom :pcm)
        at-once (atom 0)
        busiest (atom 0)
        handle  (fn [request]
                 (let [body  (some-> (:body request) slurp)
                       input (try (:input (json/parse-string body true)) (catch Exception _ nil))]
                   (swap! asked conj {:method (:request-method request)
                                      :uri    (:uri request)
                                      :type   (get-in request [:headers "content-type"])
                                      :body   body})
                   (swap! busiest max (swap! at-once inc))
                   (Thread/sleep 44)
                   (swap! at-once dec)
                   (case @answer
                     :pcm  {:status 200 :headers {"Content-Type" "audio/pcm"}
                            :body (java.io.ByteArrayInputStream. (tone (tone-seconds input) speech/pcm-rate))}
                     :wav  {:status 200 :headers {"Content-Type" "audio/wav"}
                            :body (java.io.ByteArrayInputStream. (wav-bytes 22050 (tone (tone-seconds input) 22050)))}
                     :rest {:status 503 :headers {"Content-Type" "text/plain"} :body "The engine is resting."})))
        stop    (server/run-server handle {:ip "127.0.0.1" :port 0 :thread 8})]
    (try
      (f {:address (str "http://127.0.0.1:" (:local-port (meta stop))) :asked asked :answer answer :busiest busiest})
      (finally
        (stop)))))

(defn- inputs
  "The words the engine was asked to say, in the order it was asked."
  [asked]
  (mapv #(:input (json/parse-string (:body %) true)) @asked))

(def ^:private site
  {:name "Raid Lab" :series "Beat 6:50" :base-url "https://example.org/joy/" :author "Dr. Thomas Ager"
   :language "en-GB" :hub "sunbeam"})

(defn- a-post [n slug title]
  {:n n :slug slug :title title :blocks []})

(defn- a-script
  "A script of these utterances, each a kind and what it says."
  [slug & utterances]
  {:slug       slug
   :utterances (vec (map-indexed (fn [i [kind say]]
                                   {:id (format "u%03d" (inc i)) :block nil :kind kind :say say :show say})
                                 utterances))})

(def ^:private sunbeam
  (a-script "sunbeam"
            [:opening "Where does the sunbeam land?"]
            [:heading "Morning light"]
            [:paragraph "The sunbeam lands on the lantern and the lantern glows."]
            [:list "Joy"]
            [:closing "The whole guide glows."]))

(def ^:private lantern
  (a-script "lantern"
            [:opening "Which lantern glows longest?"]
            [:heading "Morning light"]
            [:paragraph "Every lantern glows with joy."]
            [:closing "The whole guide glows."]))

(defn- decoded
  "The samples of an audio file as ffmpeg decodes them, 16 bit mono at 22050 Hz."
  ^bytes [file]
  (let [raw    (str (fs/path @scratch (str "decoded-" (System/nanoTime) ".raw")))
        answer (common/run-command ["ffmpeg" "-hide_banner" "-nostdin" "-loglevel" "error" "-y" "-i" (str file)
                                    "-ac" "1" "-ar" "22050" "-f" "s16le" raw])]
    (when-not (zero? (:exit answer))
      (throw (ex-info (str "ffmpeg could not decode " file ": " (:err answer)) {})))
    (let [bytes (fs/read-all-bytes raw)]
      (fs/delete raw)
      bytes)))

(defn- level
  "How loud decoded samples are around a time: the root mean square of 20 ms, where full
  scale is 1."
  [^bytes pcm seconds]
  (let [middle (long (* seconds 22050))
        from   (max 0 (- middle 220))
        to     (min (quot (alength pcm) 2) (+ middle 220))]
    (Math/sqrt (/ (reduce + (map (fn [i] (let [v (/ (sample-at pcm i) 32768.0)] (* v v))) (range from to)))
                  (double (max 1 (- to from)))))))

(defn- edn-of
  "The value in a text of EDN."
  [text]
  (edn/read-string text))

(defn- near?
  "True when two numbers are within a margin of each other."
  [a b margin]
  (<= (Math/abs (double (- a b))) margin))

;; ---------------------------------------------------------------------------------------
;; The small parts

(deftest the-silences-and-the-times-are-counted-from-the-samples
  (testing "0.35 seconds lie between two utterances and 0.8 seconds after a heading, and none after the last"
    (let [lined (speech/timeline [{:id "u001" :kind :opening :samples 22050}
                                  {:id "u002" :kind :heading :samples 11025}
                                  {:id "u003" :kind :paragraph :samples 44100}
                                  {:id "u004" :kind :closing :samples 2205}]
                                 22050)]
      (is (= [{:id "u001" :start 0.0 :end 1.0}
              {:id "u002" :start 1.35 :end 1.85}
              {:id "u003" :start 2.65 :end 4.65}
              {:id "u004" :start 5.0 :end 5.1}]
             (:utterances lined)))
      (is (= [7717 17640 7717 0] (:silences lined)) "the silences in samples at 22050 Hz")
      (is (= (+ 22050 7717 11025 17640 44100 7717 2205) (:samples lined)))
      (is (= 5.1 (:duration lined)) "the audio ends with the last utterance")))
  (testing "the same utterances at 24000 Hz take the same times"
    (let [lined (speech/timeline [{:id "u001" :kind :paragraph :samples 24000}
                                  {:id "u002" :kind :heading :samples 12000}
                                  {:id "u003" :kind :list :samples 1717}]
                                 24000)]
      (is (= [8400 19200 0] (:silences lined)))
      (is (= [0.0 1.35 2.65] (map :start (:utterances lined))))
      (is (= [1.0 1.85 2.722] (map :end (:utterances lined))) "1717 samples are 0.0715 seconds, written to the thousandth")
      (is (= 2.722 (:duration lined)))))
  (testing "one utterance alone has no silence, and no utterance gives no audio"
    (is (= {:utterances [{:id "u001" :start 0.0 :end 0.5}] :silences [0] :samples 11025 :duration 0.5}
           (speech/timeline [{:id "u001" :kind :heading :samples 11025}] 22050)))
    (is (= {:utterances [] :silences [] :samples 0 :duration 0.0} (speech/timeline [] 22050)))))

(deftest a-wav-is-written-and-read-back
  (let [file (str (fs/path @scratch "wav" "joy.wav"))
        pcm  (tone 0.44 24000)]
    (testing "written from pieces and read as one"
      (speech/write-wav! file 24000 [pcm (byte-array 44) pcm])
      (let [{:keys [rate channels bits data]} (speech/read-wav file)]
        (is (= [24000 1 16] [rate channels bits]))
        (is (= (+ 44 (* 2 (alength ^bytes pcm))) (alength ^bytes data)))
        (is (= (+ 44 44 (* 2 (alength ^bytes pcm))) (fs/size file)) "44 bytes open a WAV file")
        (is (= (seq pcm) (take (alength ^bytes pcm) (seq data))))
        (is (every? zero? (take 44 (drop (alength ^bytes pcm) (seq data)))))))
    (testing "ffprobe reads it as 16 bit mono PCM of the seconds its samples make"
      (let [told (speech/probe file)]
        (is (= ["pcm_s16le" 1 24000] [(:codec told) (:channels told) (:rate told)]))
        (is (near? (+ 0.44 0.44 (/ 22 24000.0)) (:seconds told) 0.001))))
    (testing "a chunk of notes before the samples is passed over"
      (let [whole  (fs/read-all-bytes file)
            notes  (.getBytes "LIST\u0004\u0000\u0000\u0000glow" "ISO-8859-1")
            joined (byte-array (concat (take 36 whole) notes (drop 36 whole)))]
        (is (= (seq (:data (speech/read-wav file)))
               (seq (:data (speech/wav-of joined "a WAV with notes")))))))
    (testing "a WAV that never learned its own size gives all the samples it holds"
      (let [whole (fs/read-all-bytes file)
            open  (byte-array (concat (take 40 whole) [0 0 0 0] (drop 44 whole)))]
        (is (= (seq (:data (speech/read-wav file)))
               (seq (:data (speech/wav-of open "a WAV of unknown size")))))))
    (testing "what is no WAV stops the run and is named"
      (is (= "a lantern is no WAV file." (stopped #(speech/wav-of (.getBytes "a lantern, not a sound" "UTF-8") "a lantern"))))
      (is (= "a lantern is a WAV file without samples."
             (stopped #(speech/wav-of (byte-array (take 36 (fs/read-all-bytes file))) "a lantern")))))))

(deftest the-engine-is-chosen-by-the-environment
  (testing "without GUIDE_TTS_URL piper speaks with the voice of publish/voice.edn"
    (let [speaker (speech/speaker {})]
      (is (= :piper (:engine speaker)))
      (is (= "en_GB-cori-medium" (:name speaker)))
      (is (= "piper" (:command speaker)))
      (is (= "piper" (get-in speaker [:key :engine])))
      (is (re-matches #"[0-9a-f]{64}" (get-in speaker [:key :model])) "the model is part of what names a WAV")
      (is (= "lantern-piper" (:command (speech/speaker {"GUIDE_PIPER" "lantern-piper"}))))))
  (testing "with GUIDE_TTS_URL the engine at that address speaks"
    (let [speaker (speech/speaker {"GUIDE_TTS_URL" " http://127.0.0.1:1717/ "})]
      (is (= {:engine :http :name "tts-1" :address "http://127.0.0.1:1717" :model "tts-1" :voice nil
              :key {:engine "http" :model "tts-1" :voice nil :seed 1717}}
             speaker))))
  (testing "GUIDE_TTS_MODEL and GUIDE_TTS_VOICE name the model and the voice of that engine"
    (let [speaker (speech/speaker {"GUIDE_TTS_URL" "http://127.0.0.1:1717" "GUIDE_TTS_MODEL" "sunbeam-2" "GUIDE_TTS_VOICE" "lantern"})]
      (is (= "sunbeam-2 lantern" (:name speaker)))
      (is (= {:engine "http" :model "sunbeam-2" :voice "lantern" :seed 1717} (:key speaker)))))
  (testing "an empty GUIDE_TTS_URL is no address"
    (is (= :piper (:engine (speech/speaker {"GUIDE_TTS_URL" "  "}))))))

(deftest a-wav-is-named-by-the-words-given-and-the-voice
  (let [piper   (speech/speaker {})
        engine  (speech/speaker {"GUIDE_TTS_URL" "http://127.0.0.1:1717"})
        another (speech/speaker {"GUIDE_TTS_URL" "http://127.0.0.1:4444" "GUIDE_TTS_VOICE" "lantern"})]
    (testing "the same words and the same voice give the same name, 64 characters of a hash"
      (is (re-matches #"[0-9a-f]{64}" (speech/wav-name piper "Joy glows.")))
      (is (= (speech/wav-name piper "Joy glows.") (speech/wav-name (speech/speaker {}) "Joy glows."))))
    (testing "other words or another voice give another name"
      (is (not= (speech/wav-name piper "Joy glows.") (speech/wav-name piper "Joy glows!")))
      (is (not= (speech/wav-name piper "Joy glows.") (speech/wav-name engine "Joy glows.")))
      (is (not= (speech/wav-name engine "Joy glows.") (speech/wav-name another "Joy glows."))))
    (testing "the address of an engine is no part of its voice"
      (is (= (speech/wav-name engine "Joy glows.")
             (speech/wav-name (speech/speaker {"GUIDE_TTS_URL" "http://127.0.0.1:4444"}) "Joy glows."))))
    (testing "the WAV is kept in publish/build/speech"
      (is (= (common/build-path "speech" (str (speech/wav-name piper "Joy glows.") ".wav"))
             (speech/wav-file (speech/wav-name piper "Joy glows.")))))
    (testing "a voice is given its own spelling of a word, whole words alone and with their capitals"
      (let [speaker {:spellings {"lantern" "lann-turn" "Joy" "Joi"}}]
        (is (= "The lann-turn glows with Joi, and lanterns bring joy." (speech/given speaker "The lantern glows with Joy, and lanterns bring joy.")))
        (is (= "Joi-lit lann-turn's glow" (speech/given speaker "Joy-lit lantern's glow")))
        (is (= "Joy glows." (speech/given {} "Joy glows.")) "a voice without spellings is given what the script says")))
    (testing "the piper voice of the guide is given Sanctum with the short a, and the engine is given the script's own words"
      (is (= "Kuldra's Sanktum flight" (speech/given piper "Kuldra's Sanctum flight")))
      (is (= "Kuldra's Sanctum flight" (speech/given engine "Kuldra's Sanctum flight"))))))

(deftest every-new-utterance-is-spoken-by-the-first-post-that-says-it
  (let [posts [{:slug "sunbeam" :utterances [{:id "u001" :wav "a" :words "Joy"} {:id "u002" :wav "b" :words "Glow"}
                                             {:id "u003" :wav "a" :words "Joy"} {:id "u004" :wav "k" :words "Kept"}]}
               {:slug "lantern" :utterances [{:id "u001" :wav "b" :words "Glow"} {:id "u002" :wav "c" :words "Light"}]}
               {:slug "candle" :utterances [{:id "u001" :wav "k" :words "Kept"} {:id "u002" :wav "a" :words "Joy"}]}]
        planned (speech/plan posts #{"k"})]
    (is (= [[{:wav "a" :words "Joy"} {:wav "b" :words "Glow"}]
            [{:wav "c" :words "Light"}]
            []]
           (map :speaks planned)))
    (is (= posts (map #(dissoc % :speaks) planned)) "each post keeps what it holds")
    (is (= [[] [] []] (map :speaks (speech/plan posts (constantly true)))) "nothing is spoken when every WAV is kept")))

;; ---------------------------------------------------------------------------------------
;; The voice file

(deftest the-voice-file-records-the-voice-its-licence-and-its-credit
  (let [voice (speech/read-voice common/voice-file)]
    (testing "the voice is British English and is not en_GB-alan"
      (is (= "en_GB-cori-medium" (:voice voice)))
      (is (str/starts-with? (:voice voice) "en_GB-"))
      (is (not (str/includes? (:voice voice) "alan"))))
    (testing "the licence is in the words of the model card, and it allows the speech to be passed on"
      (is (= "CC BY 4.0 (Hi-Fi Multi-Speaker English TTS Dataset, NVIDIA Corporation)" (:licence voice)))
      (is (re-find #"(?i)public domain|CC0|CC BY|CC-BY" (:licence voice)))
      (is (not (re-find #"(?i)all rights reserved|NC|non-?commercial" (:licence voice))))
      (is (= "https://huggingface.co/rhasspy/piper-voices/blob/main/en/en_GB/cori/medium/MODEL_CARD" (:model-card voice))))
    (testing "where it was fetched from, with the bytes and the hash of each file"
      (is (= "https://huggingface.co/rhasspy/piper-voices/tree/main/en/en_GB/cori/medium" (:fetched-from voice)))
      (is (= ["en_GB-cori-medium.onnx" "en_GB-cori-medium.onnx.json"] (map :name (:files voice))))
      (is (= [63221984 6354] (map :bytes (:files voice))))
      (is (every? #(= (str "https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_GB/cori/medium/" (:name %)) (:address %))
                  (:files voice))))
    (testing "the credit line names the voice, its reader, its dataset and its licence"
      (doseq [words ["en_GB-cori-medium" "Cori Samuel" "LibriVox" "Hi-Fi Multi-Speaker English TTS Dataset" "NVIDIA" "CC BY 4.0"
                     "https://creativecommons.org/licenses/by/4.0/" "synthetic"]]
        (is (str/includes? (:credit-line voice) words) words)))
    (testing "every voice that was considered is kept with the licence of its card"
      (is (= 11 (count (:considered voice))))
      (is (every? #(and (string? (:voice %)) (string? (:licence %)) (boolean? (:qualifies %))) (:considered voice)))
      (is (= [false] (distinct (map :qualifies (filter #(str/includes? (:voice %) "alan") (:considered voice))))))))
  (testing "a voice file without what the site shows stops the run and names what is missing"
    (let [file (str (fs/path @scratch "voice" "lantern.edn"))
          held {:voice "en_GB-lantern-medium" :licence "public domain" :credit-line "The narration is the voice of a lantern."
                :files [{:name "lantern.onnx" :address "https://example.org/lantern.onnx" :bytes 1717
                         :sha256 (common/hash-of "a lantern")}]}]
      (common/write-edn! file held)
      (is (= held (speech/read-voice file)))
      (common/write-edn! file (dissoc held :credit-line))
      (is (= (str file ": the voice file has no :credit-line.") (stopped #(speech/read-voice file))))
      (common/write-edn! file (assoc-in held [:files 0 :sha256] "glow"))
      (is (= (str file ": each of :files needs :name, :address, :bytes and :sha256.") (stopped #(speech/read-voice file))))
      (common/write-edn! file (assoc held :spellings {"lantern" "lan7ern"}))
      (is (str/includes? (stopped #(speech/read-voice file)) "the spelling of \"lantern\" is \"lan7ern\""))
      (is (str/includes? (stopped #(speech/read-voice (str file ".none"))) "the voice file is not there")))))

(deftest the-files-of-the-voice-are-fetched-when-missing-and-checked
  (let [source (str (fs/path @scratch "fetch" "far" "joy.onnx"))
        folder (str (fs/path @scratch "fetch" "near"))
        words  "a model of 1717 joys"
        asked  {:name "joy.onnx" :address (str "file://" source) :bytes (count words)}]
    (common/write-text! source words)
    (binding [speech/*voice-dir* folder]
      (let [named (assoc asked :sha256 (common/file-hash source))
            kept  (str (fs/path folder "joy.onnx"))]
        (testing "a file that is missing is fetched into the folder of the voice"
          (is (str/includes? (with-out-str (is (= kept (speech/fetch! named))))
                             (str "fetched joy.onnx, " (count words) " bytes")))
          (is (= words (common/read-text kept))))
        (testing "a file that is there with its bytes is not fetched again"
          (fs/delete source)
          (is (= "" (with-out-str (is (= kept (speech/fetch! named))))))
          (is (= ["joy.onnx"] (map fs/file-name (fs/list-dir folder)))))
        (testing "what has another hash than the voice file names is not kept"
          (common/write-text! source "a model of 4444 joys")
          (fs/delete kept)
          (is (str/includes? (stopped #(speech/fetch! named)) "It was not kept."))
          (is (= [] (fs/list-dir folder)) "nothing stays behind, neither the file nor a part of it"))
        (testing "a file that cannot be fetched stops the run with the address"
          (fs/delete source)
          (is (str/includes? (stopped #(speech/fetch! named))
                             (str "The voice file joy.onnx could not be fetched from file://" source))))))))

;; ---------------------------------------------------------------------------------------
;; Piper, with a stand-in that writes a tone for each line

(defn- stand-in-for-piper
  "A function in the place of common/run-command that does what piper does with -i and -d:
  one WAV for each line, named by a number that only rises. It notes each command it is
  given. names turns the place of a line into the number of its file."
  [commands names]
  (fn [command & _]
    (swap! commands conj (vec command))
    (let [after (fn [word] (second (drop-while #(not= word %) command)))
          lines (remove str/blank? (str/split-lines (common/read-text (after "-i"))))]
      (doseq [[i line] (map-indexed vector lines)]
        (speech/write-wav! (str (fs/path (after "-d") (str (names i) ".wav"))) 22050 [(tone (tone-seconds line) 22050)]))
      {:exit 0 :out "" :err ""})))

(defn- a-piper-voice
  "A speaker whose two voice files are already in the folder of the voice."
  [folder]
  (common/write-text! (str (fs/path folder "glow.onnx")) "a model")
  (common/write-text! (str (fs/path folder "glow.onnx.json")) "{}")
  {:engine  :piper
   :name    "en_GB-glow-medium"
   :command "piper"
   :files   [{:name "glow.onnx.json" :address "file:///nowhere/glow.onnx.json" :bytes 2 :sha256 (common/hash-of "json")}
             {:name "glow.onnx" :address "file:///nowhere/glow.onnx" :bytes 7 :sha256 (common/hash-of "model")}]
   :options ["--no-normalize"]
   :key     {:engine "piper" :voice "en_GB-glow-medium"}})

(deftest piper-speaks-all-the-new-utterances-of-a-post-with-one-process
  (let [folder (str (fs/path @scratch "piper" "voice"))
        words  ["Where does the sunbeam land?" "Morning light" "The sunbeam lands on the lantern." "Joy" "The whole guide glows."]]
    (binding [common/*build-dir* (str (fs/path @scratch "piper" "build"))
              speech/*voice-dir* folder]
      (let [speaker  (a-piper-voice folder)
            pieces   (mapv (fn [w] {:wav (speech/wav-name speaker w) :words w}) words)
            commands (atom [])
            folders  (atom [])]
        (testing "one command is given every line, the model, its settings and the options of the voice"
          ;; the names 8, 9, 10, 11, 12 are in another order as words than as numbers
          (with-redefs [common/run-command (stand-in-for-piper commands #(+ 8 %))]
            (speech/speak! speaker pieces))
          (is (= 1 (count @commands)) "the model is loaded once for the whole post")
          (let [command (first @commands)]
            (is (= ["piper" "-m" (str (fs/path folder "glow.onnx")) "-c" (str (fs/path folder "glow.onnx.json")) "-i"]
                   (take 6 command)))
            (is (= "-d" (nth command 7)))
            (swap! folders conj (str (fs/parent (nth command 6))))
            (is (= ["--no-normalize"] (drop 9 command)))))
        (testing "each WAV is kept under the name of its own words, 16 bit mono at the rate piper wrote"
          (doseq [{:keys [wav words]} pieces]
            (let [{:keys [rate channels bits data]} (speech/read-wav (speech/wav-file wav))]
              (is (= [22050 1 16] [rate channels bits]))
              (is (= (seq (tone (tone-seconds words) 22050)) (seq data)) words)))
          (is (= 5 (count (fs/glob (common/build-path "speech") "*.wav")))))
        (testing "words that are kept are not planned again, and new words alone are spoken"
          (let [post    {:slug "sunbeam" :utterances (conj pieces {:wav (speech/wav-name speaker "A new dawn") :words "A new dawn"})}
                planned (speech/plan [post] #(fs/exists? (speech/wav-file %)))]
            (is (= [{:wav (speech/wav-name speaker "A new dawn") :words "A new dawn"}] (:speaks (first planned))))))
        (testing "no line gives no command"
          (reset! commands [])
          (with-redefs [common/run-command (stand-in-for-piper commands identity)]
            (speech/speak! speaker []))
          (is (= [] @commands)))
        (testing "fewer WAV files than lines stop the run"
          (with-redefs [common/run-command (fn [command & _]
                                             (let [out (second (drop-while #(not= "-d" %) command))]
                                               (swap! folders conj (str (fs/parent out)))
                                               (speech/write-wav! (str (fs/path out "44.wav")) 22050 [(tone 0.44 22050)])
                                               {:exit 0 :out "" :err ""}))]
            (is (= "piper was given 2 lines and wrote 1 WAV files."
                   (stopped #(speech/speak! speaker [{:wav "x" :words "Dawn"} {:wav "y" :words "Dusk"}]))))))
        (testing "a piper that is not installed stops the run with what to do"
          (with-redefs [common/run-command (fn [& _] {:exit 127 :out "" :err "Cannot run program \"piper\""})]
            (is (str/includes? (stopped #(speech/speak! speaker [{:wav "x" :words "Dawn"}]))
                               "Install it with pip install piper-tts, name it with GUIDE_PIPER, or set GUIDE_TTS_URL."))))
        (testing "a piper that fails stops the run with its last words"
          (with-redefs [common/run-command (fn [& _] {:exit 1 :out "" :err "a first line\nValueError: no glow\n"})]
            (is (= "piper ended with 1: a first line ValueError: no glow"
                   (stopped #(speech/speak! speaker [{:wav "x" :words "Dawn"}]))))))
        (testing "words over two lines are never given to a voice"
          (is (str/includes? (stopped #(speech/speak! speaker [{:wav "x" :words "Dawn\nDusk"}])) "one line of words")))
        (testing "the folder a piper worked in is taken away, whether it ended well or not"
          (is (= 2 (count @folders)))
          (is (not-any? fs/exists? @folders)))))))

(deftest the-piper-voice-of-the-guide-speaks-when-it-is-here
  (let [speaker (speech/speaker {})
        here?   (and (zero? (:exit (common/run-command [(:command speaker) "--version"])))
                     (every? #(fs/exists? (fs/path (speech/voice-dir) (:name %))) (:files speaker)))]
    (if here?
      (binding [common/*build-dir* (str (fs/path @scratch "voice-of-the-guide" "build"))]
        (let [words    ["May this writing benefit all beings." "Joy glows."]
              pieces   (mapv (fn [w] {:wav (speech/wav-name speaker w) :words w}) words)
              real     common/run-command
              commands (atom [])]
          (with-redefs [common/run-command (fn [& args] (swap! commands conj (first args)) (apply real args))]
            (speech/speak! speaker pieces))
          (is (= 1 (count (filter #(= (:command speaker) (first %)) @commands))) "one piper process for both utterances")
          (let [[long-one short-one] (map #(speech/read-wav (speech/wav-file (:wav %))) pieces)
                seconds              (fn [sound] (/ (alength ^bytes (:data sound)) 2.0 (:rate sound)))]
            (is (= [22050 1 16] ((juxt :rate :channels :bits) long-one)))
            (is (= [22050 1 16] ((juxt :rate :channels :bits) short-one)))
            (is (< 1.5 (seconds long-one) 5.0) "six words take a few seconds")
            (is (< 0.5 (seconds short-one) (seconds long-one)) "two words take less")
            (is (< 0.01 (level (:data long-one) (/ (seconds long-one) 2))) "and there is sound in the middle"))))
      (println "piper or the voice of publish/voice.edn is not in the scratch folder, so the voice itself was not tried"))))

;; ---------------------------------------------------------------------------------------
;; The engine at an address

(deftest the-http-engine-posts-each-utterance-and-keeps-what-it-is-answered
  (with-engine
    (fn [{:keys [address asked answer]}]
      (binding [common/*build-dir* (str (fs/path @scratch "engine" "build"))]
        (let [speaker (speech/speaker {"GUIDE_TTS_URL" (str address "/")})
              piece   (fn [words] {:wav (speech/wav-name speaker words) :words words})]
          (testing "the request is a POST of JSON to /v1/audio/speech with model, input, response_format pcm and seed 1717"
            (speech/speak! speaker [(piece "Joy glows.") (piece "The lantern glows with joy.")])
            (is (= 2 (count @asked)))
            (is (= [[:post "/v1/audio/speech"]] (distinct (map (juxt :method :uri) @asked))))
            (is (every? #(str/starts-with? (str (:type %)) "application/json") @asked))
            (is (= [{:model "tts-1" :input "Joy glows." :response_format "pcm" :seed 1717}
                    {:model "tts-1" :input "The lantern glows with joy." :response_format "pcm" :seed 1717}]
                   (map #(json/parse-string (:body %) true) @asked))))
          (testing "the answer, 16 bit mono PCM at 24000 Hz, is kept as a WAV that holds the very tone"
            (doseq [words ["Joy glows." "The lantern glows with joy."]]
              (let [{:keys [rate channels bits data]} (speech/read-wav (speech/wav-file (speech/wav-name speaker words)))]
                (is (= [24000 1 16] [rate channels bits]))
                (is (= (Math/round (* 24000 (tone-seconds words))) (quot (alength ^bytes data) 2)))
                (is (= (seq (tone (tone-seconds words) 24000)) (seq data)) words))))
          (testing "a voice named by GUIDE_TTS_VOICE goes with the request, and a model named by GUIDE_TTS_MODEL"
            (reset! asked [])
            (let [named (speech/speaker {"GUIDE_TTS_URL" address "GUIDE_TTS_MODEL" "sunbeam-2" "GUIDE_TTS_VOICE" "lantern"})]
              (speech/speak! named [{:wav (speech/wav-name named "Joy glows.") :words "Joy glows."}])
              (is (= [{:model "sunbeam-2" :input "Joy glows." :response_format "pcm" :seed 1717 :voice "lantern"}]
                     (map #(json/parse-string (:body %) true) @asked)))))
          (testing "an answer that is a WAV file is kept at the rate it names"
            (reset! answer :wav)
            (speech/speak! speaker [(piece "A new dawn")])
            (let [{:keys [rate data]} (speech/read-wav (speech/wav-file (speech/wav-name speaker "A new dawn")))]
              (is (= 22050 rate))
              (is (= (seq (tone (tone-seconds "A new dawn") 22050)) (seq data)))))
          (testing "an engine that answers no sound stops the run with its status and the words"
            (reset! answer :rest)
            (is (= (str "The engine at " address "/v1/audio/speech answered 503 for \"Dusk\".")
                   (stopped #(speech/speak! speaker [(piece "Dusk")]))))
            (is (not (fs/exists? (speech/wav-file (speech/wav-name speaker "Dusk"))))))))))
  (testing "an address where no engine listens stops the run and is named"
    (let [speaker (speech/speaker {"GUIDE_TTS_URL" "http://127.0.0.1:9"})]
      (is (str/starts-with? (stopped #(speech/speak! speaker [{:wav "x" :words "Dawn"}]))
                            "The engine at http://127.0.0.1:9/v1/audio/speech did not answer")))))

;; ---------------------------------------------------------------------------------------
;; The stage, on two small posts spoken by the small engine

(deftest the-stage-writes-the-mp3-the-timing-and-the-media-of-each-post
  (with-engine
    (fn [{:keys [address asked answer]}]
      (binding [common/*build-dir*  (str (fs/path @scratch "stage" "build"))
                common/*public-dir* (str (fs/path @scratch "stage" "public"))]
        (let [series  {:site site :posts [(a-post 21 "sunbeam" "Where does the sunbeam land?")
                                          (a-post 43 "lantern" "Which lantern glows longest?")]}
              speaker (speech/speaker {"GUIDE_TTS_URL" address})
              mp3     (fn [slug] (common/public-path "audio" (str slug ".mp3")))
              timing  (fn [slug] (common/read-edn (common/timing-file slug)))
              run     (fn [] (let [done (atom nil)
                                   said (with-out-str (reset! done (speech/make! {:speaker speaker})))]
                               (assoc @done :said said)))]
          (common/write-edn! (common/manifest-file) series)
          (common/write-edn! (common/script-file "sunbeam") sunbeam)
          (common/write-edn! (common/script-file "lantern") lantern)
          (let [first-run (run)]
            (testing "both posts are made, and words two posts share are asked for once"
              (is (= {:made 2 :kept 0 :gone 0 :utterances 9 :spoken 7}
                     (select-keys first-run [:made :kept :gone :utterances :spoken])))
              (is (= (sort (distinct (map :say (mapcat :utterances [sunbeam lantern])))) (sort (inputs asked))))
              (is (= 7 (count (fs/glob (common/build-path "speech") "*.wav")))))
            (testing "the run says what it does, one line for each step of each post"
              (doseq [line ["voice tts-1, spoken by http at "
                            "posts 2: 2 to make, 0 unchanged since the last run"
                            "post 21 sunbeam: speaks 5 of its 5 utterances"
                            "post 43 lantern: speaks 2 of its 4 utterances"
                            "post 21 sunbeam: wrote audio/sunbeam.mp3, 0.1 minutes, "
                            "post 43 lantern: wrote audio/lantern.mp3, 0.1 minutes, "]]
                (is (str/includes? (:said first-run) line) line)))
            (testing "the task prints the number of MP3 files, the hours of audio and the megabytes written"
              (let [printed (with-out-str (#'speech/report first-run))
                    bytes   (+ (fs/size (mp3 "sunbeam")) (fs/size (mp3 "lantern")))]
                (is (str/includes? printed "posts 2, made 2, unchanged since the last run 0\n"))
                (is (str/includes? printed "utterances of the posts made 9, spoken in this run 7, every other taken from publish/build/speech\n"))
                (is (str/includes? printed (str "MP3 files 2, hours of audio 0.00, megabytes " (format "%.1f" (/ bytes 1048576.0)) "\n")))
                (is (= {:files 2 :bytes bytes} (select-keys (speech/tally series) [:files :bytes])))
                (is (near? (+ (:duration (timing "sunbeam")) (:duration (timing "lantern"))) (:seconds (speech/tally series)) 0.0001)))))
          (doseq [[script post] [[sunbeam (first (:posts series))] [lantern (second (:posts series))]]
                  :let [slug (:slug script) lined (timing slug) told (speech/probe (mp3 slug))]]
            (testing (str "the MP3 of " slug " is MP3, mono, 22050 Hz, 32 kbit/s, with its tags")
              (is (= ["mp3" 1 22050] [(:codec told) (:channels told) (:rate told)]))
              (is (near? 32000 (:bit-rate told) 1000))
              (is (= {:title (:title post) :artist "Dr. Thomas Ager" :album "Beat 6:50" :track (str (inc (:n post)))}
                     (select-keys (:tags told) [:title :artist :album :track])))
              (is (nil? (:comment (:tags told))) "the credit of the piper voice is not written into what another engine spoke"))
            (testing (str "the timing of " slug " is {:slug :voice :duration :utterances} and follows its script")
              (is (= #{:slug :voice :duration :utterances} (set (keys lined))))
              (is (= [slug "tts-1"] [(:slug lined) (:voice lined)]))
              (is (= (map :id (:utterances script)) (map :id (:utterances lined))))
              (is (every? #(= #{:id :start :end} (set (keys %))) (:utterances lined)))
              (is (= 0.0 (:start (first (:utterances lined)))))
              (doseq [[said placed] (map vector (:utterances script) (:utterances lined))]
                (is (near? (tone-seconds (:say said)) (- (:end placed) (:start placed)) 0.0011)
                    (str (:say said) " lasts as long as the tone the engine gave for it")))
              (is (= (map #(if (= :heading (:kind %)) 0.8 0.35) (butlast (:utterances script)))
                     (map (fn [before after] (/ (Math/round (* 1000.0 (- (:start after) (:end before)))) 1000.0))
                          (:utterances lined) (rest (:utterances lined))))
                  "0.35 seconds lie between two utterances and 0.8 seconds after a heading")
              (is (= (:duration lined) (:end (last (:utterances lined)))) "the audio ends with the last utterance")
              (is (near? (:duration lined) (:seconds told) 0.1) "and the file is as long as the timing says"))
            (testing (str "the sound of " slug " lies where its timing says")
              (let [pcm (decoded (mp3 slug))]
                (is (near? (:duration lined) (/ (alength pcm) 2 22050.0) 0.001) "decoded, the MP3 has the samples of the timing")
                (doseq [{:keys [id start end]} (:utterances lined)]
                  (is (< 0.05 (level pcm (+ start 0.06))) (str id " sounds 60 ms after its start"))
                  (is (< 0.05 (level pcm (- end 0.06))) (str id " sounds 60 ms before its end")))
                (doseq [[before after] (map vector (:utterances lined) (rest (:utterances lined)))]
                  (is (> 0.005 (level pcm (+ (:end before) 0.06))) (str "silence 60 ms after " (:id before)))
                  (is (> 0.005 (level pcm (- (:start after) 0.06))) (str "silence 60 ms before " (:id after))))))
            (testing (str "the loudness of " slug " is -19 LUFS, and no peak passes full scale")
              (let [{:keys [lufs peak]} (speech/measure (mp3 slug))]
                (is (near? -19.0 lufs 0.25) (str lufs " LUFS"))
                (is (< peak -1.0) (str peak " dBFS"))))
            (testing (str "the media entry of " slug " names the file, its bytes and its seconds")
              (is (= {:mp3 {:path (str "audio/" slug ".mp3") :bytes (fs/size (mp3 slug)) :seconds (:duration lined)}}
                     (get (common/media) slug)))))
          (let [written (fn [] (mapv (fn [slug] [(common/file-hash (mp3 slug)) (common/read-text (common/timing-file slug))
                                                 (str (fs/last-modified-time (mp3 slug)))])
                                     ["sunbeam" "lantern"]))
                before  (written)]
            (testing "a second run asks the engine nothing and changes no file"
              (reset! asked [])
              (is (= {:made 0 :kept 2 :gone 0 :utterances 0 :spoken 0}
                     (select-keys (run) [:made :kept :gone :utterances :spoken])))
              (is (= [] @asked))
              (is (= before (written))))
            (testing "one utterance with new words is the one thing spoken, and its post the one post made"
              (common/write-edn! (common/script-file "lantern")
                                 (assoc-in lantern [:utterances 2 :say] "Every lantern glows with delight and joy."))
              (let [again (run)]
                (is (= {:made 1 :kept 1 :gone 0 :utterances 4 :spoken 1}
                       (select-keys again [:made :kept :gone :utterances :spoken])))
                (is (= ["Every lantern glows with delight and joy."] (inputs asked)))
                (is (= (first before) (first (written))) "the other post keeps its bytes and its date")
                (is (near? (+ 0.22 (:duration (edn-of (second (second before))))) (:duration (timing "lantern")) 0.002)
                    "two more words make the post 0.22 seconds longer")))
            (testing "a change in what is shown alone makes nothing again"
              (reset! asked [])
              (common/write-edn! (common/script-file "sunbeam") (assoc-in sunbeam [:utterances 3 :show] "Joy, shown anew"))
              (is (= {:made 0 :kept 2} (select-keys (run) [:made :kept])))
              (is (= [] @asked)))
            (testing "a new title makes the MP3 again from the WAVs that are kept, since the title is in its tags"
              (common/write-edn! (common/manifest-file) (assoc-in series [:posts 0 :title] "Where do the 44 sunbeams land?"))
              (is (= {:made 1 :kept 1 :spoken 0} (select-keys (run) [:made :kept :spoken])))
              (is (= [] @asked))
              (is (= "Where do the 44 sunbeams land?" (:title (:tags (speech/probe (mp3 "sunbeam"))))))
              (is (= (second (first before)) (common/read-text (common/timing-file "sunbeam"))) "the timing is the same"))
            (testing "an MP3 that is gone is made again from the WAVs that are kept"
              (fs/delete (mp3 "lantern"))
              (is (= {:made 1 :kept 1 :spoken 0} (select-keys (run) [:made :kept :spoken])))
              (is (fs/exists? (mp3 "lantern")))
              (is (= [] @asked)))
            (testing "an engine that stops answering stops the run, and what was written stays"
              (reset! answer :rest)
              (common/write-edn! (common/script-file "lantern") (assoc-in lantern [:utterances 2 :say] "Dusk falls gently."))
              (is (str/includes? (stopped #(with-out-str (speech/make! {:speaker speaker}))) "answered 503 for \"Dusk falls gently.\""))
              (is (fs/exists? (mp3 "lantern")))
              (reset! answer :pcm)
              (is (= {:made 1 :kept 1 :spoken 1} (select-keys (run) [:made :kept :spoken]))))
            (testing "the audio, the timing and the media entry of a post that is gone are taken away"
              (common/write-edn! (common/manifest-file) (update series :posts subvec 0 1))
              (is (= {:made 1 :kept 0 :gone 1} (select-keys (run) [:made :kept :gone])))
              (is (not (fs/exists? (mp3 "lantern"))))
              (is (not (fs/exists? (common/timing-file "lantern"))))
              (is (= ["sunbeam"] (keys (common/media))))
              (is (fs/exists? (mp3 "sunbeam")))
              (is (= {:files 1} (select-keys (speech/tally (update series :posts subvec 0 1)) [:files]))))
            (testing "a post without a script says in one sentence what to run"
              (common/write-edn! (common/manifest-file) (update series :posts conj (a-post 44 "candle" "Which candle?")))
              (is (= "publish/build/script/candle.edn is not written yet. Run bb guide:script first."
                     (stopped #(with-out-str (speech/make! {:speaker speaker}))))))))))))

(deftest the-stage-speaks-three-posts-at-a-time
  (is (= 3 speech/posts-at-a-time))
  (with-engine
    (fn [{:keys [address asked busiest]}]
      (binding [common/*build-dir*  (str (fs/path @scratch "three" "build"))
                common/*public-dir* (str (fs/path @scratch "three" "public"))]
        (let [slugs   ["dawn" "noon" "dusk" "moon" "star"]
              series  {:site site :posts (vec (map-indexed (fn [i slug] (a-post i slug (str "The light of " slug))) slugs))}
              speaker (speech/speaker {"GUIDE_TTS_URL" address})]
          (common/write-edn! (common/manifest-file) series)
          (doseq [slug slugs]
            (common/write-edn! (common/script-file slug)
                               (a-script slug [:opening (str "The light of " slug)] [:paragraph (str "Joy glows at " slug ".")]
                                         [:closing "The whole guide glows."])))
          (let [done (atom nil)]
            (with-out-str (reset! done (speech/make! {:speaker speaker})))
            (is (= {:made 5 :kept 0 :utterances 15 :spoken 11} (select-keys @done [:made :kept :utterances :spoken])))
            (is (= 11 (count @asked)) "the closing all five share is asked for once")
            (is (<= 2 @busiest 3) (str "three posts are spoken at once and never more, and the engine held " @busiest))
            (is (= slugs (map :slug (:written @done))) "what was written comes back in the order of the posts")
            (is (every? #(fs/exists? (common/public-path "audio" (str % ".mp3"))) slugs))
            (is (= (set slugs) (set (keys (common/media)))) "five posts written together lose no entry of the media")))))))

(deftest a-stop-ends-the-task-with-one-sentence-and-1
  (let [program (str "(require 'guide.speech)"
                     "(with-redefs [guide.speech/make! (fn [] (throw (ex-info \"The engine at a lantern did not answer\" {:stop true})))]"
                     "  (guide.speech/-main))")
        answer  (common/run-command [bb "-cp" (common/in-root "publish" "src") "-e" program])]
    (is (= 1 (:exit answer)))
    (is (= "The engine at a lantern did not answer\n" (:err answer)))
    (is (= "" (:out answer)))))

;; ---------------------------------------------------------------------------------------
;; All 34 posts, as they are on disk

(def ^:private megabyte 1000000)

(deftest all-34-posts-have-their-mp3-and-their-timing
  (let [held     (common/manifest)
        posts    (:posts held)
        mp3      (fn [post] (common/public-path (common/public-rel :mp3 (:slug post))))
        missing  (remove #(fs/exists? (mp3 %)) posts)]
    (is (= 34 (count posts)))
    (is (= [] (map :slug missing)) "every post has its MP3 in speedrunning-guide/audio; bb guide:speech writes them")
    (when (empty? missing)
      (let [media   (common/media)
            checked (doall
                     (pmap (fn [post]
                             (let [slug   (:slug post)
                                   file   (mp3 post)
                                   told   (speech/probe file)
                                   lined  (common/read-edn (common/timing-file slug))
                                   script (common/read-edn (common/script-file slug))]
                               {:post post :slug slug :bytes (fs/size file) :told told :lined lined :script script
                                :heard (speech/measure file)}))
                           posts))]
        (doseq [{:keys [post slug bytes told lined script heard]} checked
                :let [placed (:utterances lined)]]
          (testing (str "post " (format "%02d" (:n post)) " " slug)
            (is (= ["mp3" 1 22050] [(:codec told) (:channels told) (:rate told)]) "ffprobe reports MP3, one channel and 22050 Hz")
            (is (near? 32000 (:bit-rate told) 1000) "at 32 kbit/s")
            (is (= {:title (:title post) :artist (:author (:site held)) :album (:series (:site held)) :track (str (inc (:n post)))}
                   (select-keys (:tags told) [:title :artist :album :track]))
                "the title, the author, the series as the album and the number of the post as the track")
            (is (some? lined) "publish/build/timing holds its timing; bb guide:speech writes it")
            (when lined
              (is (= slug (:slug lined)))
              (is (string? (:voice lined)))
              (is (= (map :id (:utterances script)) (map :id placed)) "the timing has the utterances of the script, in order")
              (is (near? (:end (last placed)) (:seconds told) 0.5) "the last :end is within half a second of the file's length")
              (is (= (:duration lined) (:end (last placed))))
              (is (= 0.0 (:start (first placed))))
              (is (every? #(< (:start %) (:end %)) placed) "every utterance takes time")
              (is (every? (fn [[before after]] (<= (:end before) (:start after))) (partition 2 1 placed))
                  "the starts rise without overlap")
              (is (every? true? (map (fn [said [before after]]
                                       (near? (if (= :heading (:kind said)) 0.8 0.35) (- (:start after) (:end before)) 0.0015))
                                     (:utterances script) (partition 2 1 placed)))
                  "0.35 seconds lie between two utterances and 0.8 seconds after a heading")
              (is (= {:path (str "audio/" slug ".mp3") :bytes bytes :seconds (:duration lined)} (:mp3 (get media slug)))
                  "publish/build/media.edn names the file, its bytes and its seconds"))
            (is (near? -19.0 (:lufs heard) 0.3) (str "its loudness is -19 LUFS, measured " (:lufs heard)))
            (is (< (:peak heard) 0.0) (str "no peak passes full scale, measured " (:peak heard) " dBFS"))
            (is (< bytes (* 15 megabyte)) "no file is over 15 MB")))
        (let [total   (reduce + (map :bytes checked))
              seconds (reduce + (map (comp :duration :lined) (filter :lined checked)))]
          (is (< total (* 90 megabyte)) (str "all 34 files together are under 90 MB, and are " total " bytes"))
          (is (< 3.5 (/ seconds 3600.0) 5.5) "between three and a half and five and a half hours of audio")
          (is (= (set (map :slug posts))
                 (set (map #(str/replace (fs/file-name %) #"\.mp3$" "") (fs/glob (common/public-path "audio") "*.mp3"))))
              "the folder holds one MP3 for each post and no other")
          (println (str "all 34 posts: " (count checked) " MP3 files, " (format "%.2f" (/ seconds 3600.0)) " hours, "
                        total " bytes, loudness from " (reduce min (map (comp :lufs :heard) checked)) " to "
                        (reduce max (map (comp :lufs :heard) checked)) " LUFS, highest peak "
                        (reduce max (map (comp :peak :heard) checked)) " dBFS")))))))
