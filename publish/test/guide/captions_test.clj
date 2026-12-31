(ns guide.captions-test
  "Tests of the Captions And Transcript.

  The centre of them is the proof over all 34 posts: each captions file opens with WEBVTT,
  every time is well formed, the cues rise without overlap and end no later than the audio
  does, no line passes 42 characters, and the words of the cues are the words of the script.
  Each file is then loaded as the track of a video element in the browser, which counts the
  cues it read. The files are read here by a small reader of WebVTT written for the tests, so
  the stage does not judge its own writing. Tests that write use a folder of their own inside
  the scratch folder and take it away again."
  (:require [babashka.fs :as fs]
            [cheshire.core :as json]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [guide.captions :as captions]
            [guide.common :as common]
            [org.httpkit.server :as server]))

;; ---------------------------------------------------------------------------------------
;; What the tests share

(def ^:private scratch
  (delay (let [parent (common/scratch-dir)]
           (fs/create-dirs parent)
           (str (fs/create-temp-dir {:dir parent :prefix "captions-test-"})))))

(use-fixtures :once
  (fn [tests]
    (tests)
    (when (realized? scratch)
      (fs/delete-tree @scratch))))

(defn- in-scratch [& parts]
  (str (apply fs/path @scratch parts)))

(defn- stopped
  "The sentence of the stop that f ran into, or nil when f ran on."
  [f]
  (try (f) nil
       (catch clojure.lang.ExceptionInfo e
         (when (:stop (ex-data e))
           (ex-message e)))))

(def ^:private time-line
  #"(\d{2,}):([0-5]\d):([0-5]\d)\.(\d{3}) --> (\d{2,}):([0-5]\d):([0-5]\d)\.(\d{3})")

(defn- read-vtt
  "A WebVTT file as {:head :cues}. A cue is {:id :start :end :lines}, its times in
  thousandths of a second, or nil where the line that holds them is not well formed."
  [text]
  (let [[head & parts] (str/split (str/trim-newline text) #"\n\n")
        ms (fn [parts] (let [[h m s t] (map parse-long parts)] (+ t (* 1000 (+ s (* 60 (+ m (* 60 h))))))))]
    {:head head
     :cues (vec (for [part parts]
                  (let [[id times & lines] (str/split-lines part)
                        found (rest (re-matches time-line (str times)))]
                    {:id    id
                     :start (when (seq found) (ms (take 4 found)))
                     :end   (when (seq found) (ms (drop 4 found)))
                     :raw   (vec lines)
                     :lines (mapv common/html->text lines)})))}))

(defn- cue-words [cues]
  (str/join " " (mapcat :lines cues)))

(defn- shown-words [script]
  (str/join " " (map :show (:utterances script))))

;; ---------------------------------------------------------------------------------------
;; The parts of the stage

(deftest a-time-is-hours-minutes-seconds-and-thousandths
  (is (= "00:00:00.000" (captions/clock 0)))
  (is (= "00:00:44.022" (captions/clock 44022)))
  (is (= "00:18:31.717" (captions/clock 1111717)))
  (is (= "01:01:01.001" (captions/clock 3661001))))

(deftest words-are-cut-into-cues-of-two-lines
  (testing "what fits on one line stays on one line"
    (is (= [["Twenty-two otters dance at sunrise."]] (captions/cues-of "Twenty-two otters dance at sunrise."))))
  (testing "exactly 42 characters is one line and 43 are two"
    (let [line (str (str/join " " (repeat 8 "glow")) " fo")]
      (is (= 42 (count line)))
      (is (= [[line]] (captions/cues-of line)))
      (is (= [2] (map count (captions/cues-of (str line "x")))))))
  (testing "84 characters are one cue where a space falls between the two lines, and 85 are two"
    (let [above "Forty-four otters sing of the golden moons"
          below "while twenty-two owls hum along in harmony"
          text  (str above " " (subs below 1))]
      (is (= [42 42 84] (map count [above below text])))
      (is (= [[above (subs below 1)]] (captions/cues-of text)))
      (is (= 2 (count (captions/cues-of (str above " " below)))))))
  (testing "longer words become several cues that lose no word and keep every line short"
    (let [text (str/join " " (repeat 11 "Seventeen joyful otters, 44 lanterns and 1111 stars."))
          cues (captions/cues-of text)]
      (is (= text (str/join " " (flatten cues))))
      (is (<= 7 (count cues) 8) "571 characters fill 7 cues of 84 at the least, and cuts at spaces cost one more")
      (is (every? #(<= 1 (count %) 2) cues))
      (is (every? #(<= (count %) 42) (flatten cues)))))
  (testing "a cue ends where a sentence ends when that costs no cue"
    (is (= [["Moonbeams rest upon the quiet lake."]
            ["Otters bring 22 lanterns and" "44 songs to the shining shore."]]
           (captions/cues-of "Moonbeams rest upon the quiet lake. Otters bring 22 lanterns and 44 songs to the shining shore."))))
  (testing "a word no line can hold stops the run and is named"
    (is (str/includes? (stopped #(captions/cues-of (str "a " (str/join (repeat 44 "o"))))) "44 characters"))))

(def ^:private small-script
  {:slug "joyful-otters"
   :utterances [{:id "u001" :block nil :kind :opening :say "Joy." :show "Joy & <light> for 22 otters."}
                {:id "u002" :block "b001" :kind :heading :say "Why do otters dance?" :show "Why do otters dance?"}
                {:id "u003" :block "b002" :kind :paragraph :say "Long." :show (str/join " " (repeat 4 "Seventeen joyful otters, 44 lanterns and 1111 stars."))}
                {:id "u004" :block "b002" :kind :paragraph :say "Glow." :show "They glow."}
                {:id "u005" :block nil :kind :closing :say "Bless you." :show "Bless you."}]})

(def ^:private small-timing
  {:slug "joyful-otters" :voice "otter" :duration 17.17
   :utterances [{:id "u001" :start 0.0 :end 1.111}
                {:id "u002" :start 1.461 :end 2.2}
                {:id "u003" :start 3.0 :end 11.44}
                {:id "u004" :start 11.79 :end 12.22}
                {:id "u005" :start 12.57 :end 17.17}]})

(deftest a-captions-file-is-webvtt
  (let [text (captions/vtt-text (captions/captions "joyful-otters" small-script small-timing))
        cues (:cues (read-vtt text))
        long-one (filter #(str/starts-with? (:id %) "u003") cues)]
    (is (str/starts-with? text (str "WEBVTT\n\nu001\n00:00:00.000 --> 00:00:01.111\nJoy &amp; &lt;light&gt; for 22 otters.\n\nu002\n"))
        "the signs of WebVTT are written as entities")
    (is (= ["u003" "u003-2" "u003-3"] (map :id long-one)) "the first cue has the identifier of its utterance")
    (is (= [3000 11440] [(:start (first long-one)) (:end (last long-one))]) "the cues fill the time of their utterance")
    (is (= (map :end (butlast long-one)) (map :start (rest long-one))))
    (testing "each cue has a share of the time in proportion to its characters"
      (let [total (reduce + (map #(count (cue-words [%])) long-one))]
        (doseq [cue long-one]
          (is (< (abs (- (- (:end cue) (:start cue)) (/ (* 8440.0 (count (cue-words [cue]))) total))) 1.01)))))))

(deftest a-timing-of-another-script-stops-the-run
  (is (str/includes? (stopped #(captions/captions "joyful-otters" small-script (update small-timing :utterances pop)))
                     "Run bb guide:speech first.")))

(deftest the-stage-writes-what-changed-and-takes-away-what-is-gone
  (binding [common/*build-dir*  (in-scratch "stage" "build")
            common/*public-dir* (in-scratch "stage" "public")]
    (let [file (common/public-path "video" "joyful-otters.vtt")
          gone (common/public-path "video" "sleepy-moon.vtt")
          mp4  (common/public-path "video" "sleepy-moon.mp4")]
      (common/write-edn! (common/manifest-file) {:posts [{:slug "joyful-otters"}]})
      (is (str/includes? (stopped captions/make!) "Run bb guide:script first."))
      (common/write-edn! (common/script-file "joyful-otters") small-script)
      (is (str/includes? (stopped captions/make!) "Run bb guide:speech first."))
      (common/write-edn! (common/timing-file "joyful-otters") small-timing)
      (common/write-text! gone "WEBVTT\n")
      (common/write-text! mp4 "moonlight")
      (common/merge-media! "joyful-otters" {:mp3 {:path "audio/joyful-otters.mp3" :bytes 1717 :seconds 17.17}})
      (common/merge-media! "sleepy-moon" {:vtt {:path "video/sleepy-moon.vtt"} :mp4 {:path "video/sleepy-moon.mp4"}})
      (is (= {:fresh 1 :kept 0 :gone 1} (select-keys (captions/make!) [:fresh :kept :gone])))
      (is (= {"joyful-otters" {:mp3 {:path "audio/joyful-otters.mp3" :bytes 1717 :seconds 17.17}
                               :vtt {:path "video/joyful-otters.vtt"}}
              "sleepy-moon"   {:mp4 {:path "video/sleepy-moon.mp4"}}}
             (common/media))
          "the entries of the other stages stay")
      (is (not (fs/exists? gone)))
      (is (fs/exists? mp4) "a file of another stage stays")
      (is (= {:fresh 0 :kept 1 :gone 0} (select-keys (captions/make!) [:fresh :kept :gone])) "a second run writes nothing")
      (fs/delete file)
      (is (= 1 (:fresh (captions/make!))) "a file that is missing is written again")
      (common/write-edn! (common/timing-file "joyful-otters") (assoc-in small-timing [:utterances 4 :end] 16.44))
      (is (= 1 (:fresh (captions/make!))) "a changed timing writes the captions again")
      (is (= 16440 (:end (last (:cues (read-vtt (common/read-text file))))))))))

(deftest the-transcript-is-grouped-by-block
  (binding [common/*build-dir* (in-scratch "transcript" "build")]
    (is (nil? (captions/transcript "joyful-otters")) "a post without a script has no transcript")
    (common/write-edn! (common/script-file "joyful-otters") small-script)
    (is (not-any? :start (mapcat :utterances (captions/transcript "joyful-otters"))) "no time before the post is spoken")
    (common/write-edn! (common/timing-file "joyful-otters") small-timing)
    (let [groups (captions/transcript "joyful-otters")]
      (is (= [nil "b001" "b002" nil] (map :block groups)))
      (is (= [["u001"] ["u002"] ["u003" "u004"] ["u005"]] (map #(map :id (:utterances %)) groups)))
      (is (= {:id "u004" :show "They glow." :kind :paragraph :start 11.79} (get-in groups [2 :utterances 1]))))))

;; ---------------------------------------------------------------------------------------
;; All 34 posts

(defn- audio-seconds
  "How long the MP3 of a post is, as ffprobe says."
  [slug]
  (parse-double (str/trim (:out (common/run-command ["ffprobe" "-v" "error" "-show_entries" "format=duration" "-of" "csv=p=0"
                                                     (common/public-path (common/public-rel :mp3 slug))])))))

(deftest every-post-has-its-captions
  (let [slugs  (map :slug (:posts (common/manifest)))
        media  (common/media)
        counts (atom {:files 0 :cues 0 :longest 0 :nearest Double/MAX_VALUE})]
    (is (= 34 (count slugs)))
    (doseq [slug slugs]
      (testing slug
        (let [text   (common/read-text (common/public-path (common/public-rel :vtt slug)))
              script (common/read-edn (common/script-file slug))
              timing (common/read-edn (common/timing-file slug))]
          (is (some? text) "the file is there; bb guide:captions writes it")
          (when text
            (let [{:keys [head cues]} (read-vtt text)
                  audio (audio-seconds slug)]
              (is (= "WEBVTT" head) "the file opens with WEBVTT")
              (is (= {:path (str "video/" slug ".vtt")} (get-in media [slug :vtt])))
              (is (= [] (remove #(and (:start %) (:end %)) cues)) "every time is well formed")
              (when (every? :start cues)
                (is (= [] (remove #(< (:start %) (:end %)) cues)) "every cue has time to be shown in")
                (is (= [] (filter (fn [[a b]] (< (:start b) (:end a))) (partition 2 1 cues))) "the cues rise without overlap")
                (is (<= (/ (:end (peek cues)) 1000.0) (min audio (:duration timing))) "the last cue ends no later than the audio")
                (swap! counts update :nearest min (- audio (/ (:end (peek cues)) 1000.0))))
              (is (= [] (filter #(> (count %) 42) (mapcat :raw cues))) "no line passes 42 characters")
              (is (every? #(<= 1 (count (:lines %)) 2) cues) "a cue has one line or two")
              (is (= (shown-words script) (cue-words cues)) "the words are the words of the script")
              (is (apply distinct? (map :id cues)))
              (testing "each utterance has its own words in its own time"
                (let [by-utterance (group-by #(str/replace (:id %) #"-\d+$" "") cues)]
                  (is (= (set (map :id (:utterances script))) (set (keys by-utterance))))
                  (is (= [] (remove (fn [[{:keys [id show]} {:keys [start end]}]]
                                      (let [own (by-utterance id)]
                                        (and (= show (cue-words own))
                                             (= [(Math/round (* 1000.0 start)) (Math/round (* 1000.0 end))]
                                                [(:start (first own)) (:end (last own))]))))
                                    (map vector (:utterances script) (:utterances timing)))))))
              (testing "and so has the transcript the pages show"
                (let [groups (captions/transcript slug)]
                  (is (= (map #(select-keys % [:id :block :show :kind]) (:utterances script))
                         (mapcat (fn [{:keys [block utterances]}] (map #(-> % (dissoc :start) (assoc :block block)) utterances)) groups)))
                  (is (= (map :start (:utterances timing)) (map :start (mapcat :utterances groups))))))
              (swap! counts #(-> %
                                 (update :files inc)
                                 (update :cues + (count cues))
                                 (update :longest max (apply max (map count (mapcat :raw cues)))))))))))
    (let [{:keys [files cues longest nearest]} @counts]
      (println (str "captions files read " files ", cues " cues ", longest line " longest
                    " characters, the last cue ends at least " (format "%.3f" nearest) " seconds before its MP3 does")))))

;; ---------------------------------------------------------------------------------------
;; The captions as the browser reads them

(defn- browser-cues
  "Loads each captions file as the track of a video element of one page in the browser, and
  returns for each what the browser read: :state, which is 2 once a track is loaded and 3
  when it failed, the number of cues under :cues, their words under :words, and the start of
  the first and the end of the last. The files come from a small server that lives as long
  as the call, since a browser reads no track from a page opened as a file."
  [texts]
  (let [page (str "<!doctype html>\n<html lang=\"en\"><head><meta charset=\"utf-8\"><title>Captions</title></head><body>\n"
                  "<pre id=\"result\"></pre>\n"
                  (str/join "\n" (map #(str "<video><track kind=\"captions\" srclang=\"en-GB\" src=\"/" % ".vtt\" default></video>")
                                      (range (count texts))))
                  "\n<script>\n"
                  "var tracks = Array.from(document.querySelectorAll(\"track\"));\n"
                  "tracks.forEach(function (t) { t.track.mode = \"showing\"; });\n"
                  "var clock = setInterval(function () {\n"
                  "  if (tracks.some(function (t) { return t.readyState < 2; })) return;\n"
                  "  clearInterval(clock);\n"
                  "  document.getElementById(\"result\").textContent = JSON.stringify(tracks.map(function (t) {\n"
                  "    var cues = Array.from(t.track.cues || []);\n"
                  "    return { state: t.readyState, cues: cues.length,\n"
                  "             words: cues.map(function (c) { return c.getCueAsHTML().textContent.replace(/\\n/g, \" \"); }).join(\" \"),\n"
                  "             first: cues.length ? cues[0].startTime : null, last: cues.length ? cues[cues.length - 1].endTime : null };\n"
                  "  }));\n"
                  "}, 22);\n"
                  "</script></body></html>\n")
        stop (server/run-server (fn [{:keys [uri]}]
                                  (if-let [n (second (re-matches #"/(\d+)\.vtt" uri))]
                                    {:status 200 :headers {"content-type" "text/vtt; charset=utf-8"} :body (nth texts (parse-long n))}
                                    {:status 200 :headers {"content-type" "text/html; charset=utf-8"} :body page}))
                                {:ip "127.0.0.1" :port 0 :thread 8})]
    (try
      (let [answer (common/run-command [(common/browser) "--headless=new" "--no-sandbox" "--disable-gpu" "--no-proxy-server"
                                        (str "--user-data-dir=" (in-scratch "browser"))
                                        "--virtual-time-budget=22000" "--dump-dom"
                                        (str "http://127.0.0.1:" (:local-port (meta stop)) "/")]
                                       {:timeout 180000})
            result (some-> (re-find #"(?s)<pre id=\"result\">(.*?)</pre>" (:out answer)) second common/html->text)]
        (if (str/blank? result)
          (throw (ex-info (str "The browser did not read the captions: exit " (:exit answer) ", " (:err answer)) {}))
          (json/parse-string result true)))
      (finally
        (stop)))))

(deftest the-browser-reads-every-cue
  (if-not (fs/exists? (common/browser))
    (println (str "The browser " (common/browser) " is not on this machine, so no captions file was loaded in it"))
    (let [slugs  (map :slug (:posts (common/manifest)))
          texts  (mapv #(or (common/read-text (common/public-path (common/public-rel :vtt %))) "") slugs)
          broken "This is a song of 22 otters and no captions file."
          heard  (browser-cues (conj texts broken))]
      (testing "the browser tells a file that holds no captions"
        (is (= 0 (:cues (last heard)))))
      (doseq [[slug text told] (map vector slugs texts heard)]
        (testing slug
          (let [cues (:cues (read-vtt text))]
            (is (= 2 (:state told)) "the track is loaded")
            (is (pos? (count cues)))
            (is (= (count cues) (:cues told)) "the browser counts the cues that were written")
            (is (= (cue-words cues) (:words told)) "and reads their words")
            (is (= [(/ (:start (first cues)) 1000.0) (/ (:end (peek cues)) 1000.0)]
                   [(double (:first told)) (double (:last told))])))))
      (println (str "tracks loaded in the browser " (count (filter #(= 2 (:state %)) (butlast heard)))
                    ", cues it reports " (reduce + (map :cues (butlast heard)))
                    ", cues written " (reduce + (map #(count (re-seq #" --> " %)) texts)))))))
