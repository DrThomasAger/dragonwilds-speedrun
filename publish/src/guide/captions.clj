(ns guide.captions
  "Feature 4 of the public guide, the Captions And Transcript.

  Reads the script of each post, publish/build/script/SLUG.edn, with its timing,
  publish/build/timing/SLUG.edn, and writes
    speedrunning-guide/video/SLUG.vtt  the captions of the post as WebVTT
    publish/build/media.edn    the :vtt entry of the post, {:path}

  A captions file opens with the line WEBVTT. Each cue shows the :show words of an utterance
  while that utterance is spoken, on at most two lines of 42 characters. An utterance that
  does not fit on two such lines is given as the fewest cues that hold it, cut at spaces and
  where it can be after a stop, a comma or the middle dot between two cells of a table. Each
  of them has a share of the utterance's time in proportion to its characters.

  The first cue of an utterance has the utterance's :id as its identifier, u012, and the
  others have it with their number, u012-2 and u012-3, since no two cues of a file may have
  the same identifier.

  (transcript slug) gives the utterances of a post with their start times, grouped by block,
  which the pages show under their players.

  A post whose script and timing have the hash of the last run, and whose file is there, is
  left alone. The captions of a post that is gone are taken away.

  The contract is publish/Contract.smile and the prompt of this feature is
  publish/prompts/04 Captions And Transcript.smile. It runs as bb guide:captions."
  (:require [babashka.fs :as fs]
            [clojure.string :as str]
            [guide.common :as common]))

(def line-limit
  "The most characters on one line of a cue."
  42)

(def lines-in-a-cue
  "The most lines a cue has."
  2)

(def cue-limit
  "The most characters a cue shows."
  (* lines-in-a-cue line-limit))

(def ^:private reader-files
  "The two files whose text decides what a captions file holds."
  [*file* (str (fs/path (fs/parent *file*) "common.clj"))])

(defn- stop
  "Ends the run with one sentence."
  [& words]
  (throw (ex-info (apply str words) {:stop true})))

;; ---------------------------------------------------------------------------------------
;; Cutting words into cues and lines

(defn- width
  "The characters some words take on a line, counted as the file writes them, so a line is
  within the limit in the file as well as on the screen."
  [text]
  (count (common/escape-html text)))

(defn- cut-cost
  "What it costs to cut between two words: least after the end of a sentence, a little more
  after a clause or the middle dot of a table, more between other words, and most right
  before a middle dot, which would then open a line."
  [before after]
  (cond
    (= "·" after)                             4000
    (re-find #"[.?!…][\"')\]]*$" before)      0
    (= "·" before)                            0
    (re-find #"[,;:][\"')\]]*$|\)$" before)   150
    :else                                     600))

(defn- squared [n] (* n n))

(defn two-lines
  "Words as the lines of one cue: one line when they fit on it, and otherwise the two most
  even lines, or nil when two lines cannot hold them."
  [words]
  (let [whole (str/join " " words)]
    (if (<= (width whole) line-limit)
      [whole]
      (->> (range 1 (count words))
           (keep (fn [i]
                   (let [above (str/join " " (take i words))
                         below (str/join " " (drop i words))
                         a     (width above)
                         b     (width below)]
                     (when (and (<= a line-limit) (<= b line-limit))
                       [(+ (squared (- a b)) (quot (cut-cost (nth words (dec i)) (nth words i)) 4))
                        [above below]]))))
           (sort-by first)
           first
           second))))

(defn cues-of
  "The words of an utterance as its cues, each a vector of one or two lines. They are the
  fewest cues that hold the words, and among those the ones that are most even and end
  where the words pause."
  [text]
  (let [words (vec (remove str/blank? (str/split (str text) #"\s+")))
        n     (count words)]
    (when-let [long-word (some #(when (> (width %) line-limit) %) words)]
      (stop "The word " (pr-str long-word) " is " (width long-word) " characters, where a line of a caption holds "
            line-limit "."))
    ;; from the last word back, the best way to show the words from each place on
    (:cues
     (get (reduce
           (fn [best from]
             (assoc best from
                    (->> (range (inc from) (inc n))
                         (map (fn [to] [to (subvec words from to)]))
                         (take-while (fn [[_ part]] (<= (width (str/join " " part)) cue-limit)))
                         (keep (fn [[to part]]
                                 (when-let [lines (two-lines part)]
                                   (let [after (best to)
                                         empty-space (- cue-limit (width (str/join " " part)))]
                                     {:cost [(inc (first (:cost after)))
                                             (+ (second (:cost after))
                                                (squared empty-space)
                                                (if (< to n) (cut-cost (peek part) (words to)) 0))]
                                      :cues (cons lines (:cues after))}))))
                         (sort-by :cost)
                         first)))
           {n {:cost [0 0] :cues nil}}
           (range (dec n) -1 -1))
          0))))

;; ---------------------------------------------------------------------------------------
;; Times

(defn- thousandths
  "Seconds as a whole number of thousandths."
  [seconds]
  (Math/round (* 1000.0 (double seconds))))

(defn clock
  "A whole number of thousandths of a second as WebVTT writes a time, 00:01:44.022."
  [ms]
  (format "%02d:%02d:%02d.%03d"
          (quot ms 3600000) (rem (quot ms 60000) 60) (rem (quot ms 1000) 60) (rem ms 1000)))

(defn- timed-cues
  "The cues of one utterance, each {:id :start :end :lines} with its times in thousandths.
  Each begins where the one before it ends, and the last ends where the utterance ends."
  [{:keys [id show start end]}]
  (let [cues    (cues-of show)
        lengths (map #(count (str/join " " %)) cues)
        total   (reduce + lengths)
        from    (thousandths start)
        span    (- (thousandths end) from)
        edges   (mapv #(+ from (Math/round (/ (* span (double %)) total))) (reductions + 0 lengths))]
    (map-indexed (fn [i lines]
                   {:id    (if (zero? i) id (str id "-" (inc i)))
                    :start (edges i)
                    :end   (edges (inc i))
                    :lines lines})
                 cues)))

;; ---------------------------------------------------------------------------------------
;; One post

(defn- timed-utterances
  "The utterances of a script, each with the :start and :end its timing gives. The run stops
  when the two do not hold the same utterances in the same order."
  [slug script timing]
  (when-not (= (map :id (:utterances script)) (map :id (:utterances timing)))
    (stop "The timing of post " slug " does not hold the utterances of its script. Run bb guide:speech first."))
  (mapv (fn [utterance time] (assoc utterance :start (:start time) :end (:end time)))
        (:utterances script) (:utterances timing)))

(defn captions
  "The captions of one post, a vector of {:id :start :end :lines} with times in thousandths
  of a second."
  [slug script timing]
  (let [cues (vec (mapcat timed-cues (timed-utterances slug script timing)))]
    (when (empty? cues)
      (stop "The script of post " slug " holds no utterance."))
    (doseq [{:keys [id start end]} cues]
      (when-not (< start end)
        (stop "The cue " id " of post " slug " has no time to be shown in.")))
    (doseq [[before after] (partition 2 1 cues)]
      (when (< (:start after) (:end before))
        (stop "The cue " (:id after) " of post " slug " starts before the cue " (:id before) " ends.")))
    cues))

(defn vtt-text
  "Cues as the text of a WebVTT file."
  [cues]
  (str "WEBVTT\n"
       (str/join (for [{:keys [id start end lines]} cues]
                   (str "\n" id "\n"
                        (clock start) " --> " (clock end) "\n"
                        (str/join "\n" (map common/escape-html lines)) "\n")))))

(defn transcript
  "The utterances of one post with their start times, grouped by block, as a vector of
  {:block :utterances [{:id :show :start :kind}]} in the order they are spoken. The opening
  and the closing are groups of their own whose :block is nil. :start is in seconds, and is
  missing while the post is not spoken yet. It is nil for a post that has no script."
  [slug]
  (when-let [script (common/read-edn (common/script-file slug))]
    (let [starts (into {} (map (juxt :id :start)) (:utterances (common/read-edn (common/timing-file slug))))]
      (->> (:utterances script)
           (partition-by :block)
           (mapv (fn [group]
                   {:block      (:block (first group))
                    :utterances (mapv (fn [{:keys [id] :as utterance}]
                                        (cond-> (select-keys utterance [:id :show :kind])
                                          (starts id) (assoc :start (starts id))))
                                      group)}))))))

;; ---------------------------------------------------------------------------------------
;; The whole series

(defn- vtt-file [slug]
  (common/public-path (common/public-rel :vtt slug)))

(defn- made?
  "True when the captions of a post are there and are the ones the last run remembered."
  [slug hash]
  (and (common/unchanged? :captions slug hash)
       (fs/exists? (vtt-file slug))
       (= (common/public-rel :vtt slug) (get-in (common/media) [slug :vtt :path]))))

(defn- take-away-gone!
  "Takes away the captions and the media entry of every post that is gone, and returns how
  many posts that were."
  [slugs]
  (let [folder (common/public-path "video")
        files  (when (fs/exists? folder)
                 (map #(str/replace (fs/file-name %) #"\.vtt$" "") (fs/glob folder "*.vtt")))
        held   (for [[slug entry] (common/media) :when (:vtt entry)] slug)
        gone   (remove slugs (distinct (concat files held)))]
    (doseq [slug gone]
      (fs/delete-if-exists (vtt-file slug))
      (common/merge-media! slug {:vtt nil}))
    (count gone)))

(defn tally
  "The numbers bb guide:captions prints, counted from the captions files of the posts of a
  manifest."
  [manifest]
  (let [files (filter fs/exists? (map (comp vtt-file :slug) (:posts manifest)))
        found (map (fn [file]
                     (let [parts (rest (str/split (common/read-text file) #"\n\n"))]
                       {:cues  (count parts)
                        :whole (count (remove #(re-find #"^u\d+-" %) parts))
                        :longest (reduce max 0 (mapcat (fn [part] (map count (drop 2 (str/split-lines part)))) parts))
                        :bytes (fs/size file)}))
                   files)]
    {:files      (count found)
     :cues       (reduce + (map :cues found))
     :utterances (reduce + (map :whole found))
     :longest    (reduce max 0 (map :longest found))
     :bytes      (reduce + (map :bytes found))}))

(defn make!
  "The stage. Writes the captions and the media entry of each post whose script or timing
  changed since the last run. Returns the manifest and what it did."
  []
  (let [manifest (common/manifest)
        code     (common/hash-of (mapv common/read-text reader-files))
        slugs    (map :slug (:posts manifest))
        read-it  (fn [file slug stage]
                   (or (common/read-edn file)
                       (stop "The " stage " of post " slug " is not written yet. Run bb guide:" stage " first.")))
        fresh    (vec (for [slug slugs
                            :let [script (read-it (common/script-file slug) slug "script")
                                  timing (read-it (common/timing-file slug) slug "speech")
                                  hash   (common/hash-of [code script timing])]
                            :when (not (made? slug hash))]
                        (do (common/write-text! (vtt-file slug) (vtt-text (captions slug script timing)))
                            (common/merge-media! slug {:vtt {:path (common/public-rel :vtt slug)}})
                            (common/remember! :captions slug hash)
                            slug)))]
    {:manifest manifest
     :fresh    (count fresh)
     :kept     (- (count slugs) (count fresh))
     :gone     (take-away-gone! (set slugs))}))

(defn- report
  [{:keys [manifest fresh kept gone]}]
  (let [{:keys [files cues utterances longest bytes]} (tally manifest)]
    (println (str "posts " (count (:posts manifest)) ", captions made " fresh ", unchanged since the last run " kept
                  (when (pos? gone) (str ", and the captions of " gone " posts that are gone taken away"))))
    (println (str "captions files " files ", cues " cues ", from " utterances " utterances"))
    (println (str "longest line " longest " characters of at most " line-limit ", bytes " bytes))))

(defn -main
  "bb guide:captions."
  [& _]
  (try
    (report (make!))
    (catch clojure.lang.ExceptionInfo e
      (if (or (:stop (ex-data e)) (:file (ex-data e)))
        (do (binding [*out* *err*] (println (ex-message e)))
            (System/exit 1))
        (throw e)))))
