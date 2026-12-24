(ns guide.video-test
  "Tests of the Read-Along Video.

  The centre of them is the proof over all 34 posts: each has its video, H.264 at 1280 by 720
  with yuv420p and an AAC track, as long as its narration, with the moov atom before the mdat
  atom, and in every one the frames at three moments show the words the timing gives for
  those moments. The tests before it give the stage two small posts of delightful words in a
  folder of their own, so every frame of a video can be held against its slide. Tests that
  write use a folder of their own inside the scratch folder and take it away again."
  (:require [babashka.fs :as fs]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [guide.common :as common]
            [guide.video :as video]))

;; ---------------------------------------------------------------------------------------
;; What the tests share

(def ^:private scratch
  (delay (let [parent (common/scratch-dir)]
           (fs/create-dirs parent)
           (str (fs/create-temp-dir {:dir parent :prefix "video-test-"})))))

(use-fixtures :once
  (fn [tests]
    (tests)
    (when (realized? scratch)
      (fs/delete-tree @scratch))))

(defn- stopped
  "The sentence of the stop that f ran into, or nil when f ran on."
  [f]
  (try (f) nil
       (catch clojure.lang.ExceptionInfo e
         (when (:stop (ex-data e))
           (ex-message e)))))

(defn- run!!
  "Runs a command that has to end well and returns what it printed."
  [& words]
  (let [{:keys [exit out err]} (common/run-command words)]
    (when-not (zero? exit)
      (throw (ex-info (str (first words) " ended with " exit ": " err) {})))
    out))

(def ^:private small-width 160)
(def ^:private small-height 90)
(def ^:private small-size (* small-width small-height))

(defn- small-greys
  "The pictures ffmpeg reads from these inputs, each as 160 by 90 bytes of grey. options
  stand before the input, such as a time to jump to."
  [options file & after]
  (let [raw (str (fs/path @scratch (str "grey-" (System/nanoTime) ".raw")))]
    (apply run!! (concat ["ffmpeg" "-nostdin" "-loglevel" "error" "-y"] options ["-i" (str file)] after
                         ["-map" "0:v:0" "-fps_mode" "passthrough"
                          "-vf" (str "scale=" small-width ":" small-height ":flags=area:out_range=pc,format=gray")
                          "-f" "rawvideo" raw]))
    (let [^bytes bytes (fs/read-all-bytes raw)]
      (fs/delete raw)
      (mapv (fn [i] (java.util.Arrays/copyOfRange bytes (int (* i small-size)) (int (* (inc i) small-size))))
            (range (quot (alength bytes) small-size))))))

(defn- apart
  "How far two small pictures are apart, the mean difference of their greys."
  [^bytes a ^bytes b]
  (loop [i 0, sum 0]
    (if (< i small-size)
      (recur (inc i) (+ sum (Math/abs (- (bit-and (aget a i) 0xff) (bit-and (aget b i) 0xff)))))
      (/ sum (double small-size)))))

(defn- nearest
  "The key of the picture in candidates, a map, that a frame is nearest to."
  [frame candidates]
  (key (apply min-key (fn [[_ picture]] (apart frame picture)) candidates)))

(defn- words-in-order [s] (str/trim (str/replace s #"\s+" " ")))

(defn- told
  "The words of the utterance a page shows, read back from its HTML."
  [html kind]
  (let [fit  (second (re-find #"(?s)<div class=\"fit\">(.*)</div></main>" html))
        text (fn [piece] (words-in-order (common/html->text (str/replace piece #"</p>" " "))))]
    (case kind
      :table (str/join " · " (remove str/blank? (map (comp common/html->text second)
                                                     (re-seq #"(?s)<t[hd]>(.*?)</t[hd]>"
                                                             (second (re-find #"(?s)<tr class=\"read\">(.*?)</tr>" fit))))))
      :quote (text (str/replace fit #"<p class=\"who\">.*?</p>" ""))
      (text fit))))

;; ---------------------------------------------------------------------------------------
;; Two small posts

(def ^:private site
  {:name "Raid Lab" :series "Beat 6:50" :base-url "https://example.org/joy/" :author "Dr. Thomas Ager"
   :language "en-GB" :hub "sunbeam"})

(defn- cell [text] {:text text :html (common/escape-html text)})

(def ^:private sunbeam-title "Where does the sunbeam land?")
(def ^:private lantern-title "Which lantern glows longest?")

(def ^:private small-manifest
  {:site site
   :pillars []
   :posts [{:n 0 :slug "sunbeam" :title sunbeam-title :next "lantern"
            :blocks [{:id "b001" :kind :heading} {:id "b002" :kind :paragraph}
                     {:id "b003" :kind :list :ordered true} {:id "b004" :kind :table
                                                             :header (mapv cell ["Joy" "Steps"])
                                                             :rows [(mapv cell ["Sunbeam" "22"]) (mapv cell ["Lantern & <light>" "44"])]}
                     {:id "b005" :kind :quote}]}
           {:n 1 :slug "lantern" :title lantern-title :blocks [{:id "b001" :kind :list}]}]})

(defn- a-script [slug & utterances]
  {:slug slug
   :utterances (vec (map-indexed (fn [i u] (merge {:id (format "u%03d" (inc i)) :block nil :say "joy"} u)) utterances))})

(def ^:private whole-guide " The whole guide can be read, heard and watched on the Raid Lab site.")

(def ^:private small-scripts
  {"sunbeam" (a-script "sunbeam"
                       {:kind :opening :show (str sunbeam-title " From the series Beat 6:50, by Dr. Thomas Ager.")}
                       {:kind :heading :block "b001" :show "Morning light"}
                       {:kind :paragraph :block "b002" :show "The sunbeam lands on 1111 lanterns & every lantern glows."}
                       {:kind :list :block "b003" :item 0 :show "1. Breathe in and smile."}
                       {:kind :list :block "b003" :item 0 :show "Breathe out and smile again."}
                       {:kind :table :block "b004" :show "Joy · Steps"}
                       {:kind :table :block "b004" :row 0 :show "Sunbeam · 22"}
                       {:kind :table :block "b004" :row 1 :show "Lantern & <light> · 44"}
                       {:kind :quote :block "b005" :who "The gardener" :show "\"Every seed is a sunrise.\""}
                       {:kind :closing :show (str "Next in the series: " lantern-title whole-guide)})
   "lantern" (a-script "lantern"
                       {:kind :opening :show (str lantern-title " From the series Beat 6:50, by Dr. Thomas Ager.")}
                       {:kind :list :block "b001" :item 0 :show "The one that is shared."}
                       {:kind :closing :show (str "This is the last post of the series. The series hub is: " sunbeam-title whole-guide)})})

(defn- a-timing
  "A timing of these utterances that are spoken for so many seconds each, with 0.35 seconds
  between two of them, as the narration has."
  [{:keys [slug utterances]} seconds]
  (loop [todo (map vector utterances seconds), at 0.0, placed []]
    (if-let [[{:keys [id]} spoken] (first todo)]
      (let [end (+ at spoken)]
        (recur (rest todo) (+ end 0.35)
               (conj placed {:id id :start (/ (Math/round (* 1000 at)) 1000.0) :end (/ (Math/round (* 1000 end)) 1000.0)})))
      {:slug slug :voice "joy" :duration (:end (peek placed)) :utterances placed})))

(def ^:private small-seconds
  {"sunbeam" [1.44 0.77 2.22 1.111 0.9 1.717 1.01 1.3 1.62 2.2]
   "lantern" [1.7 1.33 2.44]})

(defn- write-small-posts! []
  (common/write-edn! (common/manifest-file) small-manifest)
  (doseq [[slug script] small-scripts
          :let [timing (a-timing script (small-seconds slug))
                mp3    (common/public-path (common/public-rel :mp3 slug))]]
    (common/write-edn! (common/script-file slug) script)
    (common/write-edn! (common/timing-file slug) timing)
    (fs/create-dirs (fs/parent mp3))
    (run!! "ffmpeg" "-nostdin" "-loglevel" "error" "-y" "-f" "lavfi" "-i" (str "sine=frequency=440:sample_rate=22050:duration=" (:duration timing))
           "-ac" "1" "-b:a" "32k" mp3)
    (common/merge-media! slug {:mp3 {:path (common/public-rel :mp3 slug) :bytes (fs/size mp3) :seconds (:duration timing)}})))

(defmacro ^:private in-a-folder
  "Runs body with working and public folders of their own."
  [folder & body]
  `(let [folder# (str (fs/path @scratch ~folder))]
     (binding [common/*build-dir*  (str (fs/path folder# "build"))
               common/*public-dir* (str (fs/path folder# "public"))]
       ~@body)))

(defn- quietly [f]
  (let [out (java.io.StringWriter.)]
    (binding [*out* out] (f))))

;; ---------------------------------------------------------------------------------------
;; The parts of the stage

(deftest a-slide-is-shown-from-the-frame-its-words-begin-in
  (is (= [7 3 12] (video/schedule {:duration 4.4 :utterances [{:start 0.0} {:start 1.44} {:start 2.0}]}))
      "1.44 seconds lie in frame 7, 2.0 seconds open frame 10 and 4.4 seconds end frame 21")
  (is (= [5] (video/schedule {:duration 1.0 :utterances [{:start 0.0}]})) "a whole second has 5 frames")
  (testing "the frames of the 34 posts"
    (doseq [{:keys [slug]} (:posts (common/manifest))
            :let [timing  (common/read-edn (common/timing-file slug))
                  frames  (video/schedule timing)
                  starts  (vec (reductions + 0 frames))]]
      (is (every? pos? frames) (str slug " shows every slide"))
      (is (every? true? (map (fn [i {:keys [start end]}]
                               ;; every frame that is on screen while the words are spoken is their own
                               (and (<= (starts i) (long (Math/floor (* 5 start))))
                                    (< (long (Math/floor (- (* 5 end) 1e-6))) (starts (inc i)))))
                             (range) (:utterances timing)))
          (str slug " shows each slide for as long as its words are spoken")))))

(deftest every-slide-shows-the-words-of-its-utterance
  (let [manifest (common/manifest)
        style    (video/style (common/read-edn common/brand-edn))
        counted  (atom 0)]
    (doseq [post (:posts manifest)
            :let [script (common/read-edn (common/script-file (:slug post)))
                  slides (video/slides manifest style post script)
                  n      (count slides)
                  escape common/escape-html
                  title  (escape (:title post))]]
      (is (= (map :id (:utterances script)) (map :id slides)))
      (is (= n (count (set (map :hash slides)))) "no two slides of a post are the same")
      (is (every? true?
                  (map (fn [i {:keys [kind show who]} {:keys [html]}]
                         (swap! counted inc)
                         (let [;; the full stop that closes a large title is not drawn
                               plain #(str/replace (words-in-order %) #"(?<=[\p{L}\d])\.(?= )" "")]
                           (and (if (#{:opening :closing} kind)
                                  (= (plain show) (plain (told html kind)))
                                  (= (words-in-order show) (told html kind)))
                                (str/includes? html "<b>Raid Lab</b>Beat 6:50</p>")
                                (str/includes? html (str "<p class=\"title\">" title "</p>"))
                                (str/includes? html (str (inc i) " of " n "</p></header>"))
                                (or (nil? who) (str/includes? html (str "<p class=\"who\">" (escape who) "</p>")))
                                (or (not (#{:paragraph :list :quote} kind)) (str/includes? html "data-least=\"40\"")))))
                       (range) (:utterances script) slides))
          (str (:slug post) " shows other words than its script"))
      (testing "a table slide holds the whole table"
        (doseq [[{:keys [kind block]} {:keys [html]}] (map vector (:utterances script) slides)
                :when (= :table kind)
                :let [{:keys [header rows]} (some #(when (= block (:id %)) %) (:blocks post))]]
          (is (= (map :text (flatten [header rows]))
                 (map (comp common/html->text second) (re-seq #"<t[hd]>(.*?)</t[hd]>" html)))))))
    (is (= 2249 @counted))))

(deftest a-cell-is-bold-where-the-post-has-it-bold
  (let [post  {:title "Joy" :blocks [{:id "b001" :kind :table :header [(cell "Split") (cell "Time")]
                                      :rows [[(cell "Sunbeam & song") {:text "44.4 best" :html "<strong>44.4</strong> <a href=\"https://youtu.be/sunbeam\">best</a>"}]]}]}
        table (:html (last (video/slides {:site site :posts [(assoc post :slug "sunbeam")]} ""
                                         (assoc post :slug "sunbeam")
                                         {:utterances [{:id "u001" :block "b001" :kind :table :row 0 :show "Sunbeam & song · 44.4 best"}]})))]
    (is (str/includes? table "<td>Sunbeam &amp; song</td><td><strong>44.4</strong> best</td>") "every other mark is left out"))
  (testing "in the series"
    (let [manifest (common/manifest)
          bold     (fn [cells] (count (filter #(str/includes? (:html %) "<strong>") cells)))]
      (doseq [post  (:posts manifest)
              :let  [style  (video/style (common/read-edn common/brand-edn))
                     script (common/read-edn (common/script-file (:slug post)))
                     drawn  (into {} (map (juxt :id :html)) (video/slides manifest style post script))]
              {:keys [id block kind]} (:utterances script)
              :when (= :table kind)
              :let  [{:keys [header rows]} (some #(when (= block (:id %)) %) (:blocks post))]]
        (is (= (bold (flatten [header rows])) (count (re-seq #"<t[dh]>[^\n]*?<strong>" (str/replace (drawn id) #"(?=<t[dh]>)" "\n"))))
            (str (:slug post) " " id))))))

(deftest the-colours-and-letters-are-those-of-the-brand
  (let [{:keys [colours type] :as brand} (common/read-edn common/brand-edn)
        style (video/style brand)]
    (doseq [k [:ink :ink-soft :paper :card :line :accent :mark]]
      (is (str/includes? style (str "--" (name k) ":" (get-in colours [k :hex]) ";"))))
    (is (str/includes? style (str "--display:" (:family-display type))))
    (is (str/includes? style (str "--text:" (:family-text type))))
    (is (= 7 (count (set (re-seq #"#[0-9a-fA-F]{3,8}\b" style)))) "the style holds no other colour")
    (is (= 1 (count (re-seq #"var\(--accent\)" style))) "accent marks the progress alone")
    (is (= "publish/brand/brand.edn names no colour :ink." (stopped #(video/style {}))))))

;; ---------------------------------------------------------------------------------------
;; The whole stage on two small posts

(deftest two-small-posts-become-videos
  (in-a-folder "small"
    (write-small-posts!)
    (let [made (atom nil)
          run  (fn [& slugs] (quietly #(reset! made (dissoc (apply video/make! slugs) :manifest))))
          file (fn [kind slug] (common/public-path (common/public-rel kind slug)))
          when-written (fn [] (into {} (for [k [:mp4 :poster] slug ["sunbeam" "lantern"]]
                                         [[k slug] (str (fs/last-modified-time (file k slug)))])))]
      (run)
      (is (= {:made 2 :kept 0 :gone 0 :slides 13 :drawn 13} @made))

      (testing "media.edn names the video and the poster and keeps the narration"
        (doseq [slug ["sunbeam" "lantern"]
                :let [{:keys [mp3 mp4 poster]} (get (common/media) slug)]]
          (is (= (str "audio/" slug ".mp3") (:path mp3)))
          (is (= {:path (str "video/" slug ".mp4") :bytes (fs/size (file :mp4 slug)) :width 1280 :height 720}
                 (dissoc mp4 :seconds)))
          (is (< (Math/abs (- (:seconds mp4) (:seconds mp3))) 0.25))
          (is (= {:path (str "video/" slug ".jpg")} poster))))

      (testing "every frame of each video shows the slide of the words spoken in it"
        (doseq [[slug script] small-scripts
                :let [timing   (common/read-edn (common/timing-file slug))
                      slides   (video/slides small-manifest (video/style (common/read-edn common/brand-edn))
                                             (common/post-of small-manifest slug) script)
                      pictures (into {} (map (fn [slide] [(:id slide) (first (small-greys [] (video/slide-picture slug slide)))])) slides)
                      frames   (small-greys [] (file :mp4 slug))
                      shown    (mapv #(nearest % pictures) frames)
                      wanted   (vec (mapcat (fn [n {:keys [id]}] (repeat n id)) (video/schedule timing) slides))]]
          (is (= (count frames) (long (Math/ceil (* 5 (:duration timing))))))
          (is (= wanted shown) slug)))

      (testing "a tab draws the picture --screenshot draws"
        (doseq [id ["u001" "u003" "u008"]
                :let [slug    "sunbeam"
                      page    (video/slide-page slug {:id id})
                      picture (str (first (fs/glob (fs/parent page) (str id "-*.png"))))
                      alone   (str (fs/path @scratch (str id "-alone.png")))
                      pixels  (fn [png] (run!! "ffmpeg" "-nostdin" "-loglevel" "error" "-i" png "-f" "framemd5" "-pix_fmt" "rgb24" "-"))]]
          (apply run!! (concat [(common/browser)] video/browser-options
                               [(str "--user-data-dir=" (fs/path @scratch "alone")) (str "--screenshot=" alone) (str (.toUri (fs/path page)))]))
          (is (= (pixels alone) (pixels picture)) id)))

      (testing "a second run makes nothing and changes no file"
        (let [before (when-written)]
          (run)
          (is (= {:made 0 :kept 2 :gone 0 :slides 0 :drawn 0} @made))
          (is (= before (when-written)))))

      (testing "one changed word draws one slide and encodes one video"
        (let [before (when-written)]
          (common/write-edn! (common/script-file "sunbeam")
                             (assoc-in (small-scripts "sunbeam") [:utterances 2 :show] "The sunbeam lands on 1717 lanterns."))
          (run)
          (is (= {:made 1 :kept 1 :gone 0 :slides 10 :drawn 1} @made))
          (is (= (select-keys before [[:mp4 "lantern"] [:poster "lantern"]])
                 (select-keys (when-written) [[:mp4 "lantern"] [:poster "lantern"]])))
          (is (= 20 (count (fs/list-dir (common/build-path "slides" "sunbeam")))) "one page and one picture for each slide")))

      (testing "a post that is gone takes its video and its poster with it and leaves the captions"
        (spit (file :vtt "lantern") "WEBVTT\n")
        (common/write-edn! (common/manifest-file) (-> small-manifest (update :posts subvec 0 1) (update-in [:posts 0] dissoc :next)))
        (common/write-edn! (common/script-file "sunbeam")
                           (assoc-in (small-scripts "sunbeam") [:utterances 9 :show]
                                     (get-in small-scripts ["lantern" :utterances 2 :show])))
        (run)
        (is (= 1 (:gone @made)))
        (is (not (fs/exists? (file :mp4 "lantern"))))
        (is (not (fs/exists? (file :poster "lantern"))))
        (is (fs/exists? (file :vtt "lantern")))
        (is (= [:mp3] (keys (get (common/media) "lantern"))))))))

(deftest a-run-that-cannot-go-on-says-why
  (in-a-folder "stops"
    (write-small-posts!)
    (testing "words that do not fit"
      (common/write-edn! (common/script-file "lantern")
                         (assoc-in (small-scripts "lantern") [:utterances 1 :show] (str/join " " (repeat 444 "glow"))))
      (let [said (stopped #(quietly (fn [] (video/make! "lantern"))))]
        (is (str/includes? (str said) "u002.html do not fit on the slide, not even at 40 pixels.") (str said)))
      (is (not (fs/exists? (common/public-path "video" "lantern.mp4")))))
    (testing "a timing of other words"
      (common/write-edn! (common/timing-file "sunbeam") (update (a-timing (small-scripts "sunbeam") (small-seconds "sunbeam")) :utterances pop))
      (is (= "The timing of sunbeam has other utterances than its script. Run bb guide:speech first."
             (stopped #(quietly (fn [] (video/make! "sunbeam")))))))
    (testing "a title the words do not hold, a narration that is not there and a slug no post has"
      (common/write-edn! (common/script-file "sunbeam") (assoc-in (small-scripts "sunbeam") [:utterances 0 :show] "Joy."))
      (common/write-edn! (common/timing-file "sunbeam") (a-timing (small-scripts "sunbeam") (small-seconds "sunbeam")))
      (is (str/includes? (str (stopped #(quietly (fn [] (video/make! "sunbeam"))))) "\"Joy.\" does not hold the title"))
      (fs/delete (common/public-path "audio" "lantern.mp3"))
      (is (= "speedrunning-guide/audio/lantern.mp3 is not written yet. Run bb guide:speech first."
             (stopped #(quietly (fn [] (video/make! "lantern"))))))
      (is (= "No post is named rainbow." (stopped #(quietly (fn [] (video/make! "rainbow")))))))))

;; ---------------------------------------------------------------------------------------
;; All 34 posts

(def ^:private most-together 110000000)
(def ^:private most-alone 15000000)

(deftest all-34-videos
  (let [manifest (common/manifest)
        media    (common/media)
        found    (vec (pmap (fn [{:keys [slug]}]
                              (let [mp4 (common/public-path (common/public-rel :mp4 slug))
                                    mp3 (common/public-path (common/public-rel :mp3 slug))
                                    jpg (common/public-path (common/public-rel :poster slug))]
                                (when (and (fs/exists? mp4) (fs/exists? jpg))
                                  {:slug slug :mp4 mp4 :jpg jpg :told (video/probe mp4) :bytes (fs/size mp4)
                                   :heard (parse-double (str/trim (run!! "ffprobe" "-v" "error" "-show_entries" "format=duration" "-of" "csv=p=0" mp3)))
                                   :atoms (filterv #{"moov" "mdat"} (video/atoms mp4))
                                   :poster (str/trim (run!! "ffprobe" "-v" "error" "-show_entries" "stream=codec_name,width,height" "-of" "csv=p=0" jpg))})))
                            (:posts manifest)))]
    (is (= 34 (count (remove nil? found))) "each post has its video and its poster")
    (doseq [{:keys [slug told bytes heard atoms poster jpg]} (remove nil? found)]
      (testing slug
        (is (= {:codec "h264" :pixels "yuv420p" :width 1280 :height 720 :rate "5/1" :audio "aac" :channels 1 :audio-rate 22050}
               (select-keys told [:codec :pixels :width :height :rate :audio :channels :audio-rate])))
        (is (<= (Math/abs (- (:seconds told) heard)) 0.5) "the video is as long as the narration")
        (is (<= (Math/abs (- (:video-seconds told) (:audio-seconds told))) 0.5))
        (is (= ["moov" "mdat"] atoms) "the video starts before all of it has arrived")
        (is (<= bytes most-alone))
        (is (= "mjpeg,1280,720" poster))
        (is (< (fs/size jpg) 80000))
        (is (= {:path (str "video/" slug ".mp4") :bytes bytes :seconds (:seconds told) :width 1280 :height 720}
               (get-in media [slug :mp4])))
        (is (= {:path (str "video/" slug ".jpg")} (get-in media [slug :poster])))))
    (let [found (remove nil? found)
          bytes (reduce + (map :bytes found))]
      (is (< bytes most-together))
      (println (str "videos " (count found) ", bytes together " bytes ", largest " (apply max (map :bytes found))
                    ", furthest from its narration "
                    (format "%.3f" (apply max (map #(Math/abs (- (:seconds (:told %)) (:heard %))) found))) " seconds")))))

(deftest three-moments-of-every-video-show-the-words-spoken-then
  (let [manifest (common/manifest)
        style    (video/style (common/read-edn common/brand-edn))
        looked   (vec (mapcat identity
                              (pmap (fn [{:keys [slug] :as post}]
                                      (let [spoken (:utterances (common/read-edn (common/timing-file slug)))
                                            slides (video/slides manifest style post (common/read-edn (common/script-file slug)))
                                            n      (count slides)
                                            grey   (memoize (fn [i] (first (small-greys [] (video/slide-picture slug (slides i))))))]
                                        (doall
                                         (for [[i part] [[(quot n 5) 0.02] [(quot n 2) 0.5] [(- n 3) 0.98]]
                                               :let [{:keys [start end]} (nth spoken i)
                                                     at    (+ start (* part (- end start)))
                                                     ;; the frame on screen at that moment
                                                     frame (first (small-greys ["-ss" (format "%.3f" (/ (Math/floor (* 5 at)) 5.0))]
                                                                               (common/public-path (common/public-rel :mp4 slug))
                                                                               "-frames:v" "1"))
                                                     near  (range (max 0 (- i 2)) (min n (+ i 3)))]]
                                           {:slug slug :i i :at at :shown (nearest frame (into {} (map (juxt identity grey)) near))
                                            :off  (apart frame (grey i))}))))
                                    (:posts manifest))))]
    (is (= 102 (count looked)))
    (is (= [] (remove #(= (:i %) (:shown %)) looked)))
    (is (every? #(< (:off %) 1.5) looked) "a frame is its slide, and no blend of two")
    (println (str "moments looked at " (count looked) ", furthest from its slide "
                  (format "%.2f" (apply max (map :off looked))) " of 255 levels of grey"))))

(deftest no-slide-was-drawn-twice-under-two-names
  (let [manifest (common/manifest)
        style    (video/style (common/read-edn common/brand-edn))
        hashes   (doall (for [post (:posts manifest)
                              slide (video/slides manifest style post (common/read-edn (common/script-file (:slug post))))]
                          (common/file-hash (video/slide-picture (:slug post) slide))))]
    (is (every? some? hashes) "every slide has its picture")
    (is (= 2249 (count (set hashes))) "every picture is its own, so no tab gave the picture of the page before")))
