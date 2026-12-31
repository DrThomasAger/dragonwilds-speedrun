(ns guide.manifest-test
  "Tests of the Guide Manifest and of guide.common, which every stage shares.

  The centre of them is the comparison with the Ghost build: for all 34 posts, the HTML
  made here against the HTML of the same post in content/blog/ghost-import.json. Tests
  that write use a folder of their own inside the scratch folder and take it away again."
  (:require [babashka.fs :as fs]
            [cheshire.core :as json]
            [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [guide.common :as common]
            [guide.manifest :as manifest]))

;; ---------------------------------------------------------------------------------------
;; What the tests share

(def ^:private scratch
  (delay (let [parent (common/scratch-dir)]
           (fs/create-dirs parent)
           (str (fs/create-temp-dir {:dir parent :prefix "manifest-test-"})))))

(use-fixtures :once
  (fn [tests]
    (tests)
    (when (realized? scratch)
      (fs/delete-tree @scratch))))

(def ^:private bb
  "The Babashka that runs these tests, for the tests that start another."
  (.orElse (.command (.info (java.lang.ProcessHandle/current))) "bb"))

(def ^:private series
  "The manifest of the 34 posts, read afresh once for all the tests."
  (delay (manifest/build)))

(def ^:private ghost
  "The HTML the Ghost build made of each post, by slug, without what the edition leaves out."
  (delay (into {} (map (juxt :slug (comp manifest/without :html)))
               (-> (common/read-text (common/in-root "content" "blog" "ghost-import.json"))
                   (json/parse-string true) :db first :data :posts))))

(def ^:private where {:file "joy/22-sunbeam.md" :line 44})

(defn- stopped
  "The data of the stop that f ran into, with its sentence under :sentence, or nil when f ran on."
  [f]
  (try (f) nil
       (catch clojure.lang.ExceptionInfo e
         (when (:stop (ex-data e))
           (assoc (ex-data e) :sentence (ex-message e))))))

(defn- numbered [markdown]
  (map-indexed (fn [i line] [(inc i) line]) (str/split markdown #"\n" -1)))

(defn- blocks-of [markdown]
  (manifest/read-blocks "joy/22-sunbeam.md" (numbered markdown)))

(defn- html-of [post]
  (str/join "\n" (map :html (:blocks post))))

(defn- bare
  "HTML stripped of its tags and of every run of white space."
  [html]
  (str/replace (common/html->text html) #"\s+" ""))

(defn- spaced
  "HTML stripped of its tags, with every run of white space made one space."
  [html]
  (str/trim (str/replace (common/html->text html) #"\s+" " ")))

(defn- first-difference
  "Where two texts first differ, with the words around that place in each, or nil when they are equal."
  [here there]
  (when (not= here there)
    (let [shorter (min (count here) (count there))
          at      (or (first (filter #(not= (nth here %) (nth there %)) (range shorter))) shorter)
          around  (fn [text] (subs text (max 0 (- at 40)) (min (count text) (+ at 40))))]
      {:at at :here (around here) :ghost (around there)})))

;; ---------------------------------------------------------------------------------------
;; guide.common

(deftest locations-are-the-contracts
  (is (fs/exists? (common/in-root "bb.edn")))
  (is (fs/exists? common/contract-file))
  (is (= 34 (count (fs/glob common/posts-dir "*.md"))))
  (is (every? fs/exists? [common/index-file common/pillars-file common/style-file common/brand-css common/brand-edn]))
  (is (str/ends-with? (str (fs/unixify (common/manifest-file))) "publish/build/manifest.edn"))
  (is (str/ends-with? (str (fs/unixify (common/media-file))) "publish/build/media.edn"))
  (is (str/ends-with? (str (fs/unixify (common/script-file "sunbeam"))) "publish/build/script/sunbeam.edn"))
  (is (str/ends-with? (str (fs/unixify (common/timing-file "sunbeam"))) "publish/build/timing/sunbeam.edn"))
  (is (str/ends-with? (str (fs/unixify (common/public-path "index.html"))) "speedrunning-guide/index.html"))
  (is (= ["sunbeam/index.html" "audio/sunbeam.mp3" "video/sunbeam.mp4" "video/sunbeam.vtt" "video/sunbeam.jpg"]
         (mapv #(common/public-rel % "sunbeam") [:page :mp3 :mp4 :vtt :poster])))
  (is (= ["index.html" "feed.xml" "podcast.xml" "sitemap.xml" "cover.jpg" "brand.css" "guide.css" "manifest.json"]
         (mapv common/public-rel [:index :feed :podcast :sitemap :cover :brand-css :guide-css :manifest])))
  (let [site {:base-url "https://example.org/joy/"}]
    (is (= "https://example.org/joy/audio/sunbeam.mp3" (common/address site (common/public-rel :mp3 "sunbeam"))))
    (is (= "https://example.org/joy/sunbeam/" (common/page-address site "sunbeam")))))

(deftest edn-is-read-and-written-as-utf8-the-same-way-every-time
  (let [file  (str (fs/path @scratch "edn" "wonder.edn"))
        value {:name "Raid Lab" :wonder "σ → ± … ← − “joy” 'light'" :numbers [22 44 1111 1717]
               :slug "sunbeam" :id "b022" :nested {:seconds 44.0 :path "audio/sunbeam.mp3" :bytes 1717}
               :set #{:lantern :candle} :nothing nil :line "two\nlines\tand a \"quote\""}]
    (is (true? (common/write-edn! file value)) "the first write writes")
    (is (= value (common/read-edn file)) "what is read is what was written")
    (is (false? (common/write-edn! file value)) "the same value a second time changes nothing")
    (is (str/includes? (String. (fs/read-all-bytes file) "UTF-8") "σ → ± … ← − “joy”") "the bytes are UTF-8")
    (is (some #(= [(unchecked-byte 0xCF) (unchecked-byte 0x83)] %) (partition 2 1 (seq (fs/read-all-bytes file))))
        "sigma is written as its two UTF-8 bytes")
    (is (nil? (common/read-edn (str file ".absent"))) "a file that is not there reads as nil")
    (testing "the same value gives the same text, whatever order its maps were built in"
      (let [pairs (map (fn [i] [(keyword (str "joy-" i)) (* i 22)]) (range 44))]
        (is (= (common/edn-text (into {} pairs)) (common/edn-text (into {} (reverse pairs)))))
        (is (= (common/edn-text (apply array-map (mapcat identity pairs)))
               (common/edn-text (apply hash-map (mapcat identity (shuffle pairs))))))))
    (testing "the keys of the contract come first and in the contract's order"
      (is (= "{:id \"b022\", :kind :heading, :text \"Joy\", :html \"<h2>Joy</h2>\", :wonder 1717}\n"
             (common/edn-text {:wonder 1717 :html "<h2>Joy</h2>" :text "Joy" :kind :heading :id "b022"}))))
    (testing "a value too long for one line is laid out one entry to a line and reads back the same"
      (let [long-value {:posts (vec (for [i (range 22)] {:n i :slug (str "sunbeam-" i) :words (* 1111 i)}))}
            text       (common/edn-text long-value)]
        (is (= 22 (count (str/split-lines text))) "each of the 22 posts has a line of its own")
        (is (every? #(<= (count %) 100) (str/split-lines text)))
        (is (= long-value (edn/read-string text)))))))

(deftest text-is-written-only-when-it-changed
  (let [file (str (fs/path @scratch "text" "deep" "joy.txt"))]
    (is (nil? (common/read-text file)))
    (is (true? (common/write-text! file "lanterns 1717 σ\n")))
    (is (= "lanterns 1717 σ\n" (common/read-text file)))
    (is (false? (common/write-text! file "lanterns 1717 σ\n")))
    (is (true? (common/write-text! file "lanterns 1111 σ\n")))
    (is (= "lanterns 1111 σ\n" (common/read-text file)))
    (is (= ["joy.txt"] (map fs/file-name (fs/list-dir (fs/parent file)))) "no half-written file is left beside it")))

(deftest a-value-has-one-hash
  (let [value {:slug "sunbeam" :numbers [22 44 1111 1717] :nested {:a 1 :b 2}}]
    (is (re-matches #"[0-9a-f]{64}" (common/hash-of value)))
    (is (= (common/hash-of value) (common/hash-of {:nested {:b 2 :a 1} :numbers '(22 44 1111 1717) :slug "sunbeam"}))
        "equal values hash the same, whatever the order of their keys")
    (is (not= (common/hash-of value) (common/hash-of (assoc value :slug "moonbeam"))))
    (is (not= (common/hash-of [22 44]) (common/hash-of [44 22])) "the order of a sequence counts")
    (is (= "6dfdb7d160ff84fb0adb4f06abd951bc72cded37e9ad6294e6c4909f40d3029d" (common/hash-of "delight 1717"))
        "the hash of a known value stays what it was, so what a stage remembered stays good")
    (let [file (str (fs/path @scratch "hash" "twenty-two.txt"))]
      (common/write-text! file "22")
      (is (= "785f3ec7eb32f30b90cd0fcf3657d388b5ff4297f2f9716ff66e9b69c05ddd09" (common/file-hash file)))
      (is (nil? (common/file-hash (str file ".absent")))))))

(deftest a-command-gives-its-output-and-its-exit-code
  (is (= {:exit 0 :out "1717\n" :err ""} (common/run-command [bb "-e" "(println 1717)"])))
  (let [failed (common/run-command [bb "-e" "(binding [*out* *err*] (println 44)) (System/exit 22)"])]
    (is (= 22 (:exit failed)))
    (is (= "44\n" (:err failed))))
  (is (= "delight 1111" (:out (common/run-command [bb "-e" "(print (slurp *in*))"] {:in "delight 1111"}))))
  (is (= "1717\n" (:out (common/run-command [bb "-e" "(println (System/getenv \"GUIDE_JOY\"))"] {:env {"GUIDE_JOY" "1717"}}))))
  (let [folder (str (fs/create-dirs (fs/path @scratch "command")))]
    (is (= (str (fs/real-path folder) "\n")
           (:out (common/run-command [bb "-e" "(println (str (babashka.fs/real-path \".\")))"] {:dir folder})))))
  (let [absent (common/run-command ["no-such-program-1717" "--joy"])]
    (is (= 127 (:exit absent)) "a program that is not installed comes back as 127")
    (is (not (str/blank? (:err absent)))))
  (testing "a command that runs past its time is stopped"
    (let [began (System/currentTimeMillis)
          slow  (common/run-command [bb "-e" "(println 22) (flush) (Thread/sleep 44000) (println 44)"] {:timeout 1717})]
      (is (= 124 (:exit slow)))
      (is (true? (:timed-out slow)))
      (is (= "22\n" (:out slow)) "what it printed before it was stopped is kept")
      (is (str/ends-with? (:err slow) "Stopped after 1717 milliseconds."))
      (is (< (- (System/currentTimeMillis) began) 22000) "and the wait ends long before the command would have")))
  (is (= {:exit 0 :out "1111\n" :err ""} (common/run-command [bb "-e" "(println 1111)"] {:timeout 44000}))
      "a command that ends in time is as if no time was set"))

(deftest media-is-merged-under-its-lock
  (binding [common/*build-dir* (str (fs/path @scratch "media-build"))]
    (is (= {} (common/media)) "no file yet reads as nothing")
    (common/merge-media! "sunbeam" {:mp3 {:path "audio/sunbeam.mp3" :bytes 1717 :seconds 44.0}})
    (common/merge-media! "sunbeam" {:vtt {:path "video/sunbeam.vtt"}})
    (common/merge-media! "moonbeam" {:mp4 {:path "video/moonbeam.mp4" :bytes 1111 :seconds 22.0 :width 1280 :height 720}})
    (is (= {"sunbeam"  {:mp3 {:path "audio/sunbeam.mp3" :bytes 1717 :seconds 44.0} :vtt {:path "video/sunbeam.vtt"}}
            "moonbeam" {:mp4 {:path "video/moonbeam.mp4" :bytes 1111 :seconds 22.0 :width 1280 :height 720}}}
           (common/media)))
    (common/merge-media! "sunbeam" {:mp3 {:path "audio/sunbeam.mp3" :bytes 2222 :seconds 44.0}})
    (is (= 2222 (get-in (common/media) ["sunbeam" :mp3 :bytes])) "a later entry of the same kind takes the place of the earlier")
    (is (= {:path "video/sunbeam.vtt"} (get-in (common/media) ["sunbeam" :vtt])) "and leaves the other kinds as they were")
    (common/merge-media! "sunbeam" {:vtt nil})
    (is (= #{:mp3} (set (keys (get (common/media) "sunbeam")))) "nil takes an entry away")
    (common/merge-media! "moonbeam" {:mp4 nil})
    (is (= #{"sunbeam"} (set (keys (common/media)))) "a post with nothing left is gone from the file")
    (testing "44 threads of this program each merge one post, and none is lost"
      (let [build common/*build-dir*]
        (run! deref (doall (for [i (range 44)]
                             (future (binding [common/*build-dir* build]
                                       (common/merge-media! (str "lantern-" i) {:poster {:path (str "video/lantern-" i ".jpg")}})))))))
      (is (= 45 (count (common/media)))))
    (testing "three other programs each merge 22 posts at the same time, and none is lost"
      (let [program (fn [who]
                      (str "(require 'guide.common)"
                           "(binding [guide.common/*build-dir* " (pr-str common/*build-dir*) "]"
                           "  (dotimes [i 22]"
                           "    (guide.common/merge-media! (str \"candle-" who "-\" i) {:mp3 {:path \"audio/candle.mp3\" :bytes 1717 :seconds 44.0}})))"))
            runs    (doall (for [who ["a" "b" "c"]]
                             (future (common/run-command [bb "-cp" (common/in-root "publish" "src") "-e" (program who)]))))]
        (is (every? #(zero? (:exit (deref %))) runs) (str/join "\n" (map #(:err (deref %)) runs)))
        (is (= (+ 45 66) (count (common/media))))
        (is (= 66 (count (filter #(str/starts-with? % "candle-") (keys (common/media))))))))
    (is (= (common/edn-text (common/media)) (common/read-text (common/media-file))) "the file is written in the one steady order")))

(deftest a-stage-remembers-what-it-read
  (binding [common/*build-dir* (str (fs/path @scratch "memory-build"))]
    (let [hash (common/hash-of ["sunbeam" 1717])]
      (is (false? (common/unchanged? :joy "sunbeam" hash)) "nothing is remembered before the first run")
      (is (= hash (common/remember! :joy "sunbeam" hash)))
      (is (true? (common/unchanged? :joy "sunbeam" hash)))
      (is (false? (common/unchanged? :joy "sunbeam" (common/hash-of ["sunbeam" 1111]))) "a changed input is seen")
      (is (false? (common/unchanged? :joy "moonbeam" hash)) "each key has its own memory")
      (is (false? (common/unchanged? :wonder "sunbeam" hash)) "and each stage its own"))))

(deftest html-and-text-turn-into-each-other
  (is (= "Joy &amp; Wonder &lt;22&gt;" (common/escape-html "Joy & Wonder <22>")))
  (is (= "a &quot;b&quot; &amp; c" (common/escape-attribute "a \"b\" & c")))
  (is (= "Joy & Wonder <22> \"44\"" (common/html->text "<p><strong>Joy</strong> &amp; Wonder &lt;22&gt; &quot;44&quot;</p>")))
  (is (= "&lt;" (common/html->text "&amp;lt;")) "an entity that was itself escaped comes back once"))

(deftest test-namespaces-answer-to-three-names
  (is (some #{'guide.manifest-test} (common/test-namespaces)))
  (is (every? #(#'common/named? 'guide.manifest-test %) ["guide.manifest-test" "manifest-test" "manifest"]))
  (is (not (#'common/named? 'guide.manifest-test "script")))
  (let [answer (common/run-command [bb "guide:test" "moonbeam-1717"] {:dir common/root})]
    (is (= 1 (:exit answer)) "a name that matches no test namespace ends with 1")
    (is (str/starts-with? (:out answer) "No test namespace is named moonbeam-1717."))))

;; ---------------------------------------------------------------------------------------
;; The marks inside a line

(deftest marks-become-html-and-plain-words
  (doseq [[markdown html text]
          [["plain words, 22 of them" "plain words, 22 of them" "plain words, 22 of them"]
           ["**bold** and *italic* and ***both***"
            "<strong>bold</strong> and <em>italic</em> and <strong><em>both</em></strong>"
            "bold and italic and both"]
           ["***Sunbeam's*** **6:50.000** run"
            "<strong><em>Sunbeam's</em></strong> <strong>6:50.000</strong> run"
            "Sunbeam's 6:50.000 run"]
           ["**Follow ***Sunbeam's*** line** home"
            "<strong>Follow <strong><em>Sunbeam's</em></strong> line</strong> home"
            "Follow Sunbeam's line home"]
           ["***Sunbeam* shines at 22:** *\"joy\"*"
            "<strong><em>Sunbeam</em> shines at 22:</strong> <em>\"joy\"</em>"
            "Sunbeam shines at 22: \"joy\""]
           ["*(A **sum of joy** is 44.)*"
            "<em>(A <strong>sum of joy</strong> is 44.)</em>"
            "(A sum of joy is 44.)"]
           ["**Joy to *Archy* or *Dotty*.** Then rest."
            "<strong>Joy to <em>Archy</em> or <em>Dotty</em>.</strong> Then rest."
            "Joy to Archy or Dotty. Then rest."]
           ["(***ChiefJoy***) and **\"the BRIGHTEST part\"**."
            "(<strong><em>ChiefJoy</em></strong>) and <strong>\"the BRIGHTEST part\"</strong>."
            "(ChiefJoy) and \"the BRIGHTEST part\"."]
           ["See [1717 joys](https://example.org/a_b?t=44) now"
            "See <a href=\"https://example.org/a_b?t=44\">1717 joys</a> now"
            "See 1717 joys now"]
           ["**[Get ready](/get-ready/)**: go"
            "<strong><a href=\"/get-ready/\">Get ready</a></strong>: go"
            "Get ready: go"]
           ["*\"joy\"* ([22:44](https://youtu.be/x?t=1717))."
            "<em>\"joy\"</em> (<a href=\"https://youtu.be/x?t=1717\">22:44</a>)."
            "\"joy\" (22:44)."]
           ["[a **bright** day](/sunbeam/)"
            "<a href=\"/sunbeam/\">a <strong>bright</strong> day</a>"
            "a bright day"]
           ["[Sir_Rebral, 0:53](https://youtu.be/oK0_U_I40DY?t=53)"
            "<a href=\"https://youtu.be/oK0_U_I40DY?t=53\">Sir_Rebral, 0:53</a>"
            "Sir_Rebral, 0:53"]
           ["`Q` then **`Esc`** closes"
            "<code>Q</code> then <strong><code>Esc</code></strong> closes"
            "Q then Esc closes"]
           ["`a*b_c<d>&[e]`"
            "<code>a*b_c&lt;d&gt;&amp;[e]</code>"
            "a*b_c<d>&[e]"]
           ["4. [any joyful spell]\" and **[any other]**"
            "4. [any joyful spell]\" and <strong>[any other]</strong>"
            "4. [any joyful spell]\" and [any other]"]
           ["Joy & Wonder, 22 < 44 > 11, ~4:35, 50%!"
            "Joy &amp; Wonder, 22 &lt; 44 &gt; 11, ~4:35, 50%!"
            "Joy & Wonder, 22 < 44 > 11, ~4:35, 50%!"]
           ["@Sir_Rebral via snake_case_name, σ 0.0908, −11.2 s, ±0.1 s, a … b, ← →"
            "@Sir_Rebral via snake_case_name, σ 0.0908, −11.2 s, ±0.1 s, a … b, ← →"
            "@Sir_Rebral via snake_case_name, σ 0.0908, −11.2 s, ±0.1 s, a … b, ← →"]
           ["{{update when joy arrives}}"
            "{{update when joy arrives}}"
            "{{update when joy arrives}}"]]]
    (testing markdown
      (let [made (manifest/inline markdown where)]
        (is (= html (:html made)))
        (is (= text (:text made)))
        (is (= text (common/html->text (:html made))) "the plain words are the HTML without its tags")
        (when-not (str/includes? markdown "`a*b")
          (is (not (re-find #"\*|`|\]\(|://" (:text made))) "the plain words hold no marks and no addresses"))))))

(deftest a-link-address-is-kept-exactly
  (doseq [address ["https://youtu.be/6WEIHo7AUf0?t=7"
                   "https://www.speedrun.com/Runescape_Dragonwilds"
                   "https://dragonwilds.runescape.wiki/w/Phase_Dash"
                   "/what-patch-1-0-1-2-changed-for-raid-speedruns/"
                   "https://example.org/joy?a=22&b=44#wonder~1717"]]
    (let [html (:html (manifest/inline (str "[joy](" address ")") where))]
      (is (= [address] (map #(common/html->text (second %)) (re-seq #"href=\"([^\"]*)\"" html)))))))

(deftest unknown-marks-stop-the-run-with-file-and-line
  (doseq [markdown ["![sun](sun.png)" "a <b>joy</b>" "<https://example.org>" "see [joy][1]" "[joy]: https://example.org"
                    "a \\* b" "_joy_" "__joy__" "joy_ and _wonder" "joy &amp; wonder" "joy &#22; wonder" "~~joy~~"
                    "**joy" "joy**" "*joy" "joy*" "a * b" "****joy****" "**joy *wonder**" "*joy **wonder*"
                    "`joy" "``joy``" "` joy `" "[joy](a b)" "[joy](x \"title\")" "[joy](x" "[joy](x(y))" "[joy]()"
                    "[[joy]](x)" "joy]" "[joy" "[](x)" "[ ](x)"]]
    (testing markdown
      (let [stop (stopped #(manifest/inline markdown where))]
        (is (some? stop) "the reader stops")
        (is (= "joy/22-sunbeam.md" (:file stop)))
        (is (= 44 (:line stop)))
        (is (str/starts-with? (str (:sentence stop)) "joy/22-sunbeam.md line 44: "))))))

;; ---------------------------------------------------------------------------------------
;; The blocks of a post

(def ^:private small-post
  (str/join "\n"
            ["***Sunbeam*** opens with **22** words."                                ; 1
             ""                                                                      ; 2
             "## What is a sunbeam?"                                                 ; 3
             ""                                                                      ; 4
             "- first *joy*"                                                         ; 5
             "- second [joy](/second-joy/)"                                          ; 6
             ""                                                                      ; 7
             "1. **Rise.**"                                                          ; 8
             "2. `Q` then shine."                                                    ; 9
             ""                                                                      ; 10
             "| Light | Seconds |"                                                   ; 11
             "|---|---|"                                                             ; 12
             "| **Dawn** | 22.44 |"                                                  ; 13
             "| Noon | |"                                                            ; 14
             ""                                                                      ; 15
             "> \"Joy arrives at 17:17.\" ([source](https://example.org/1717))"      ; 16
             ""                                                                      ; 17
             ""                                                                      ; 18
             "{{update when the next sunbeam lands}}"                                ; 19
             ""                                                                      ; 20
             "<!-- series-nav -->"                                                   ; 21
             "**← Previous:** [Before the dawn](/before-the-dawn/)"                   ; 22
             ""                                                                      ; 23
             "**Next →** [After the dusk](/after-the-dusk/)"                          ; 24
             ""                                                                      ; 25
             "**Series index:** [All the light](/all-the-light/)"                    ; 26
             "<!-- /series-nav -->"                                                  ; 27
             ""]))

(deftest a-small-post-gives-every-kind-of-block
  (let [blocks (blocks-of small-post)
        by-id  (into {} (map (juxt :id identity)) blocks)]
    (is (= ["b001" "b002" "b003" "b004" "b005" "b006" "b007" "b008" "b009" "b010"] (mapv :id blocks)))
    (is (= [:paragraph :heading :list :list :table :quote :paragraph :paragraph :paragraph :paragraph] (mapv :kind blocks)))
    (is (= [1 3 5 8 11 16 19 22 24 26] (mapv :line blocks)))
    (testing "a paragraph"
      (is (= {:id "b001" :kind :paragraph :line 1 :text "Sunbeam opens with 22 words."
              :html "<p><strong><em>Sunbeam</em></strong> opens with <strong>22</strong> words.</p>"}
             (by-id "b001"))))
    (testing "a heading"
      (is (= {:id "b002" :kind :heading :line 3 :level 2 :text "What is a sunbeam?" :html "<h2>What is a sunbeam?</h2>"}
             (by-id "b002"))))
    (testing "a list"
      (is (= {:id "b003" :kind :list :line 5 :ordered false :text "first joy\nsecond joy"
              :html "<ul>\n<li>first <em>joy</em></li>\n<li>second <a href=\"/second-joy/\">joy</a></li>\n</ul>"
              :items [{:text "first joy" :html "first <em>joy</em>"}
                      {:text "second joy" :html "second <a href=\"/second-joy/\">joy</a>"}]}
             (by-id "b003"))))
    (testing "a numbered list"
      (is (= {:id "b004" :kind :list :line 8 :ordered true :text "Rise.\nQ then shine."
              :html "<ol>\n<li><strong>Rise.</strong></li>\n<li><code>Q</code> then shine.</li>\n</ol>"
              :items [{:text "Rise." :html "<strong>Rise.</strong>"} {:text "Q then shine." :html "<code>Q</code> then shine."}]}
             (by-id "b004"))))
    (testing "a table"
      (is (= {:id "b005" :kind :table :line 11 :text "Light\tSeconds\nDawn\t22.44\nNoon\t"
              :html (str "<table>\n<thead>\n<tr>\n<th>Light</th>\n<th>Seconds</th>\n</tr>\n</thead>\n<tbody>\n"
                         "<tr>\n<td><strong>Dawn</strong></td>\n<td>22.44</td>\n</tr>\n"
                         "<tr>\n<td>Noon</td>\n<td></td>\n</tr>\n</tbody>\n</table>")
              :header [{:text "Light" :html "Light"} {:text "Seconds" :html "Seconds"}]
              :rows [[{:text "Dawn" :html "<strong>Dawn</strong>"} {:text "22.44" :html "22.44"}]
                     [{:text "Noon" :html "Noon"} {:text "" :html ""}]]}
             (by-id "b005"))))
    (testing "a quotation"
      (is (= {:id "b006" :kind :quote :line 16 :text "\"Joy arrives at 17:17.\" (source)"
              :html "<blockquote>\n<p>\"Joy arrives at 17:17.\" (<a href=\"https://example.org/1717\">source</a>)</p>\n</blockquote>"}
             (by-id "b006"))))
    (testing "a placeholder marks its block as waiting"
      (is (= {:id "b007" :kind :paragraph :line 19 :waiting true :text "{{update when the next sunbeam lands}}"
              :html "<p>{{update when the next sunbeam lands}}</p>"}
             (by-id "b007")))
      (is (= ["b007"] (map :id (filter :waiting blocks)))))
    (testing "the series navigation marks its three paragraphs"
      (is (= ["b008" "b009" "b010"] (map :id (filter :nav blocks))))
      (is (= {:id "b008" :kind :paragraph :line 22 :nav true :text "← Previous: Before the dawn"
              :html "<p><strong>← Previous:</strong> <a href=\"/before-the-dawn/\">Before the dawn</a></p>"}
             (by-id "b008"))))
    (testing "the words a reader is given leave the navigation and the placeholder out"
      (is (= (+ 5 4 4 4 5 5) (manifest/words-of blocks))))
    (testing "a placeholder inside a list or a table marks that block too"
      (is (= [true] (map :waiting (blocks-of "- joy\n- {{update when 22}}"))))
      (is (= [true] (map :waiting (blocks-of "| Joy |\n|---|\n| {{update when 44}} |")))))))

(deftest unknown-blocks-stop-the-run-with-file-and-line
  (doseq [[markdown line]
          [["# One sun" 1]
           ["Joy.\n\n### Three suns" 3]
           ["###### Six suns" 1]
           ["####### Seven suns" 1]
           ["## Joy ##" 1]
           ["##Joy" 1]
           ["Joy.\n\n```\ncode 1717\n```" 3]
           ["Joy.\n\n~~~\ncode 1717\n~~~" 3]
           ["Joy.\n\n    indented 22" 3]
           ["Joy.\n\n\tindented 44" 3]
           ["Joy.\n\n---\n\nWonder." 3]
           ["***" 1]
           ["___" 1]
           ["Joy\n===" 2]
           ["* joy\n* wonder" 1]
           ["+ joy" 1]
           ["1) joy" 1]
           ["1. joy\n3. wonder" 2]
           ["2. joy" 1]
           ["- joy\n  - nested wonder" 2]
           ["- joy\n  that runs on" 2]
           ["- joy\n1. wonder" 2]
           ["- " 1]
           ["A paragraph of joy\nthat runs over two lines." 2]
           ["## A heading\nand words right under it." 2]
           ["Words.\n## A heading right under them" 2]
           ["Words.\n- a list right under them" 2]
           ["> joy\n> wonder" 2]
           ["> > nested joy" 1]
           ["> - a list in a quotation" 1]
           ["> ## a heading in a quotation" 1]
           [">joy with no space" 1]
           [">" 1]
           ["<div>joy</div>" 1]
           ["<!-- a comment of joy -->" 1]
           ["<!-- series-nav -->\n<!-- series-nav -->" 2]
           ["Joy.\n\n<!-- /series-nav -->" 3]
           ["<!-- series-nav -->\n**Next →** [Joy](/joy/)" nil]
           ["<!-- series-nav -->\nWords that are no navigation.\n<!-- /series-nav -->" 2]
           ["<!-- series-nav -->\n## A heading\n<!-- /series-nav -->" 2]
           ["| Joy | Wonder |" 1]
           ["| Joy | Wonder |\n| 22 | 44 |" 2]
           ["| Joy | Wonder |\n|:---|---:|\n| 22 | 44 |" 2]
           ["| Joy | Wonder |\n| --- | --- |\n| 22 | 44 |" 2]
           ["| Joy | Wonder |\n|---|---|" 2]
           ["| Joy | Wonder |\n|---|---|\n| 22 |" 3]
           ["| Joy | Wonder |\n|---|---|\n| 22 | 44 | 1717 |" 3]
           ["| Joy |\n|---|---|\n| 22 | 44 |" 1]
           ["| Joy | Wonder |\n|---|---|\n| 22 | 44" 3]
           ["| Joy | Wonder |\n|---|---|\n| `a|b` | 44 |" 3]
           ["[joy]: https://example.org" 1]
           ["Joy {{update when 22" 1]
           ["Joy update when 44}}" 1]
           ["Joy.\n\nWonder with an ![image](sun.png) inside." 3]
           ["- joy\n- wonder **unclosed" 2]
           ["| Joy |\n|---|\n| _marked_ |" 3]]]
    (testing (pr-str markdown)
      (let [stop (stopped #(blocks-of markdown))]
        (is (some? stop) "the reader stops")
        (is (= "joy/22-sunbeam.md" (:file stop)))
        (is (= line (:line stop)))
        (is (str/starts-with? (str (:sentence stop))
                              (if line (str "joy/22-sunbeam.md line " line ": ") "joy/22-sunbeam.md: ")))))))

(deftest words-are-counted-by-letters-and-digits
  (is (= 0 (manifest/count-words "")))
  (is (= 0 (manifest/count-words " → ← … ± − ")))
  (is (= 1 (manifest/count-words "6:50.000")))
  (is (= 5 (manifest/count-words "Joy & Wonder → 22 (±0.1 s)")))
  (is (= 4 (manifest/count-words "Light\tSeconds\nDawn\t22.44"))))

;; ---------------------------------------------------------------------------------------
;; One post file

(defn- write-post!
  "Writes a small post into the scratch folder and returns its file."
  [file-name front-matter body]
  (let [file (str (fs/path @scratch "posts" file-name))]
    (common/write-text! file (str "---\n" front-matter "\n---\n" body))
    file))

(def ^:private joyful-front-matter
  (str/join "\n"
            ["title: What is a sunbeam worth at 6:50?"
             "slug: what-is-a-sunbeam"
             "excerpt: 'What is a sunbeam? It is light that arrives at 17:17, and it''s yours.'"
             "tags:"
             "- '#beat-650'"
             "- movement-tech"
             "- sunbeam 6:50"
             "author: Dr. Thomas Ager"
             "meta_title: What is a sunbeam?"
             "meta_description: A sunbeam is light. 1717 of them make a day."
             "feature_image_alt: A sunbeam over the Sanctum"
             "canonical: https://drthomasager.com/what-is-a-sunbeam/"
             "pillar: movement-tech"
             "series_order: 22"
             "prev: /before-the-dawn/"
             "next: null"
             "status: 'draft: ready to publish'"]))

(deftest a-post-file-becomes-a-post
  (let [file (write-post! "22-what-is-a-sunbeam.md" joyful-front-matter (str small-post "\n"))
        post (manifest/read-post file)]
    (is (= {:n 22 :slug "what-is-a-sunbeam" :title "What is a sunbeam worth at 6:50?"
            :excerpt "What is a sunbeam? It is light that arrives at 17:17, and it's yours."
            :author "Dr. Thomas Ager" :pillar "movement-tech" :series-order 22
            :prev "before-the-dawn" :next nil :tags ["#beat-650" "movement-tech" "sunbeam 6:50"]
            :meta-title "What is a sunbeam?" :meta-description "A sunbeam is light. 1717 of them make a day."
            :words 27}
           (dissoc post :blocks :source)))
    (is (str/ends-with? (:source post) "posts/22-what-is-a-sunbeam.md"))
    (is (= 10 (count (:blocks post))))
    (is (= 20 (:line (first (:blocks post)))) "a block's line is its line in the file, after the 19 lines of front matter")
    (is (= (mapv #(dissoc % :line) (blocks-of small-post)) (mapv #(dissoc % :line) (:blocks post))))
    (testing "a file with Windows line ends reads the same"
      (let [windows (str (fs/path @scratch "posts" "44-what-is-a-sunbeam.md"))]
        (spit windows (str/replace (common/read-text file) "\n" "\r\n") :encoding "UTF-8")
        (is (= (:blocks post) (:blocks (manifest/read-post windows))))))
    (testing "what only the Ghost import reads may be left out"
      (let [short (str/join "\n" (remove #(re-find #"^(feature_image_alt|canonical|status):" %) (str/split-lines joyful-front-matter)))
            other (manifest/read-post (write-post! "66-what-is-a-sunbeam.md" short (str small-post "\n")))]
        (is (= (dissoc post :blocks :source :n) (dissoc other :blocks :source :n)))
        (is (= (mapv #(dissoc % :line) (:blocks post)) (mapv #(dissoc % :line) (:blocks other))))))))

(deftest a-sentence-the-edition-names-is-left-out-whole
  (let [offer "Join the moonlight list and 22 lanterns arrive."]
    (is (= "> Look up. [Sing](https://example.org/joy/)." (manifest/without (str "> Look up. [Sing](https://example.org/joy/). " offer) [offer])))
    (is (= "> Look up." (manifest/without (str "> " offer " Look up.") [offer])) "wherever in the line it was")
    (is (= "Join the moonlight list." (manifest/without "Join the moonlight list." [offer])) "and any other sentence stays")
    (is (= offer (manifest/without offer []))))
  (testing "in the series"
    (doseq [sentence (:without common/edition)]
      (is (= 34 (count (filter #(str/includes? (common/read-text (common/in-root (:source %))) sentence) (:posts @series))))
          "every post has the offer in its file"))
    (is (empty? (for [post (:posts @series), block (:blocks post)
                      :when (some #(str/includes? (:text block) %) (cons "mailing list" (:without common/edition)))]
                  (:id block)))
        "and none has it in the guide")))

(deftest a-post-file-that-is-not-understood-stops-the-run
  (doseq [[label file-name front-matter body line]
          [["a file name that is not NN-slug.md" "sunbeam.md" joyful-front-matter "Joy.\n" nil]
           ["a file name with capitals" "22-Sunbeam.md" joyful-front-matter "Joy.\n" nil]
           ["a key the reader does not know" "22-a.md" (str joyful-front-matter "\nmoonbeam: 1717") "Joy.\n" nil]
           ["a key that is missing" "22-b.md" (str/replace joyful-front-matter "pillar: movement-tech\n" "") "Joy.\n" nil]
           ["a slug with capitals" "22-c.md" (str/replace joyful-front-matter "slug: what-is-a-sunbeam" "slug: What_Is") "Joy.\n" nil]
           ["a neighbour that is no /slug/" "22-d.md" (str/replace joyful-front-matter "prev: /before-the-dawn/" "prev: before the dawn") "Joy.\n" nil]
           ["an order that is no number" "22-e.md" (str/replace joyful-front-matter "series_order: 22" "series_order: twenty-two") "Joy.\n" nil]
           ["tags that are no list" "22-f.md" (str/replace joyful-front-matter "tags:\n- '#beat-650'\n- movement-tech\n- sunbeam 6:50" "tags: sunbeam") "Joy.\n" nil]
           ["an empty title" "22-g.md" (str/replace joyful-front-matter "title: What is a sunbeam worth at 6:50?" "title: ''") "Joy.\n" nil]
           ["front matter that is no YAML" "22-h.md" "title: [unclosed" "Joy.\n" nil]
           ["an unknown construct in the body" "22-i.md" joyful-front-matter "Joy.\n\n### Three suns\n" 22]]]
    (testing label
      (let [file (write-post! file-name front-matter body)
            stop (stopped #(manifest/read-post file))]
        (is (some? stop) "the reader stops")
        (is (str/ends-with? (str (:file stop)) (str "posts/" file-name)))
        (is (= line (:line stop))))))
  (testing "a file with no front matter"
    (let [file (str (fs/path @scratch "posts" "22-j.md"))]
      (common/write-text! file "Joy with no front matter.\n")
      (is (some? (stopped #(manifest/read-post file)))))))

;; ---------------------------------------------------------------------------------------
;; The pillars, the index and the checks across posts, on a small series of light

(def ^:private small-pillars
  (str/join "\n"
            ["# Pillars of light"
             ""
             "| # | Pillar | Ghost tag (slug) | Posts | Reader need | Reader question it answers |"
             "|---|---|---|---|---|---|"
             "| 0 | Start Here | `light-22` | 1 (00) | Orientation | \"Where is the light?\" |"
             "| 1 | **Sun & Moon** | `sun-and-moon` | 3 (00-02) | Wonder | \"How do 1717 lanterns shine?\" |"
             ""
             "## Pillar 1: Sun & Moon"
             ""
             "**Promise:** every lantern lit, with ***joy***."
             "Sources: the sky."
             ""]))

(deftest the-pillars-come-from-their-table-and-their-promises
  (let [file (str (fs/path @scratch "pillars" "PILLARS.md"))]
    (common/write-text! file small-pillars)
    (is (= [{:id "light-22" :title "Start Here" :description "Where is the light?" :need "Orientation" :question "Where is the light?"}
            {:id "sun-and-moon" :title "Sun & Moon" :need "Wonder" :question "How do 1717 lanterns shine?"
             :promise "every lantern lit, with joy."
             :description "How do 1717 lanterns shine? Every lantern lit, with joy."}]
           (manifest/read-pillars file)))
    (testing "a file the reader does not understand stops the run"
      (doseq [[label text line]
              [["no table" "# Pillars of light\n\nWords alone.\n" nil]
               ["a tag that is not one slug written as code" (str/replace small-pillars "`sun-and-moon`" "Sun And Moon") 6]
               ["a column that is missing" (str/replace small-pillars "Reader need" "Need") nil]
               ["a row that does not end with |" (str/replace small-pillars "shine?\" |" "shine?\"") 6]
               ["a mark the reader does not know" (str/replace small-pillars "**Sun & Moon**" "__Sun & Moon__") 6]]]
        (testing label
          (common/write-text! file text)
          (let [stop (stopped #(manifest/read-pillars file))]
            (is (some? stop))
            (is (str/ends-with? (str (:file stop)) "pillars/PILLARS.md"))
            (is (= line (:line stop)))))))))

(deftest the-index-gives-the-reading-order
  (let [file (str (fs/path @scratch "index" "INDEX.md"))]
    (common/write-text! file (str "# Index\n\n| # | Title |\n|---|---|\n"
                                  "| 00 | [Light](posts/00-light-0.md) |\n| 01 | [More light](posts/01-light-1.md) |\n"))
    (is (= ["content/blog/posts/00-light-0.md" "content/blog/posts/01-light-1.md"] (manifest/read-index file)))
    (is (= [] (manifest/read-index (str file ".absent"))))))

(defn- light-post!
  "Writes post k of a small series of three and returns it as read."
  [k]
  (let [neighbour (fn [j] (if (<= 0 j 2) (str "/light-" j "/") "null"))
        nav       (remove nil? [(when (pos? k) (str "**← Previous:** [Light " (dec k) "](/light-" (dec k) "/)"))
                                (when (< k 2) (str "**Next →** [Light " (inc k) "](/light-" (inc k) "/)"))
                                "**Series index:** [Light 0](/light-0/)"])]
    (manifest/read-post
     (write-post! (str "0" k "-light-" k ".md")
                  (str/join "\n" [(str "title: Light " k)
                                  (str "slug: light-" k)
                                  (str "excerpt: The light of lantern " (* 22 (inc k)) ".")
                                  "tags:"
                                  "- '#beat-650'"
                                  "- sun-and-moon"
                                  "author: Dr. Thomas Ager"
                                  (str "meta_title: Light " k)
                                  "meta_description: A lantern of joy."
                                  "feature_image_alt: A lantern"
                                  (str "canonical: https://drthomasager.com/light-" k "/")
                                  "pillar: sun-and-moon"
                                  (str "series_order: " k)
                                  (str "prev: " (neighbour (dec k)))
                                  (str "next: " (neighbour (inc k)))
                                  "status: 'draft: ready to publish'"])
                  (str "Joy number " k ", see [the hub](/light-0/) and [the sun](https://example.org/sun?t=1717).\n\n"
                       manifest/nav-open "\n" (str/join "\n\n" nav) "\n" manifest/nav-close "\n")))))

(deftest posts-that-disagree-stop-the-run
  (let [pillars [{:id "light-22" :title "Start Here" :description "Where is the light?"}
                 {:id "sun-and-moon" :title "Sun & Moon" :description "How do 1717 lanterns shine?"}]
        posts   (mapv light-post! [0 1 2])
        index   (mapv :source posts)
        base    "https://example.org/joy/"
        made    (manifest/assemble (reverse posts) pillars index base)]
    (testing "three posts that agree make a manifest, whatever order they were read in"
      (is (= ["light-0" "light-1" "light-2"] (map :slug (:posts made))))
      (is (= {:name "Raid Lab" :series "Beat 6:50" :base-url base :author "Dr. Thomas Ager" :language "en-GB"
              :description "The light of lantern 22." :hub "light-0"
              :repository "https://github.com/DrThomasAger/dragonwilds-speedrun"
              :app (:app common/edition)}
             (:site made)))
      (is (not (contains? (:site (manifest/assemble (reverse posts) pillars index nil)) :base-url))
          "a site without an address has no word about it")
      (is (= pillars (:pillars made)))
      (is (not-any? :author (:posts made)) "the author is the site's")
      (is (= [2 3 2] (map #(count (filter :nav (:blocks %))) (:posts made)))))
    (doseq [[label change file-end has-line]
            [["a pillar that is in no table" #(assoc-in % [1 :pillar] "moonless") "01-light-1.md" false]
             ["a prev that is not the post before" #(assoc-in % [1 :prev] "light-2") "01-light-1.md" false]
             ["a next that is not the post after" #(assoc-in % [1 :next] nil) "01-light-1.md" false]
             ["a slug two posts share" #(assoc-in % [1 :slug] "light-0") nil false]
             ["a file number that is not the series order" #(assoc-in % [1 :n] 44) "01-light-1.md" false]
             ["a second author" #(assoc-in % [2 :author] "Another Writer") nil false]
             ["a link to a post that is not in the series"
              #(update-in % [1 :blocks 0 :html] str/replace "/light-0/" "/light-1717/") "01-light-1.md" true]
             ["a link that is neither a post nor a full address"
              #(update-in % [1 :blocks 0 :html] str/replace "https://example.org/sun?t=1717" "mailto:joy") "01-light-1.md" true]
             ["a navigation whose Next points elsewhere"
              #(update-in % [1 :blocks 2 :html] str/replace "/light-2/" "/light-0/") "01-light-1.md" true]
             ["a navigation whose Series index is not the hub"
              #(update-in % [2 :blocks 2 :html] str/replace "/light-0/" "/light-1/") "02-light-2.md" true]]]
      (testing label
        (let [stop (stopped #(manifest/assemble (change posts) pillars index base))]
          (is (some? stop) "the run stops")
          (when file-end (is (str/ends-with? (str (:file stop)) file-end)))
          (is (= has-line (some? (:line stop)))))))
    (testing "an index in another order"
      (let [stop (stopped #(manifest/assemble posts pillars (vec (reverse index)) base))]
        (is (= "content/blog/INDEX.md" (:file stop)))))
    (testing "an index that leaves a post out"
      (is (= "content/blog/INDEX.md" (:file (stopped #(manifest/assemble posts pillars (vec (butlast index)) base))))))
    (testing "no post at all"
      (is (some? (stopped #(manifest/assemble [] pillars [] base)))))))

;; ---------------------------------------------------------------------------------------
;; The series of 34 posts

(deftest the-series-is-34-posts-in-reading-order
  (let [{:keys [site pillars posts]} @series]
    (is (= 34 (count posts)))
    (is (= (range 34) (map :n posts)))
    (is (= (range 34) (map :series-order posts)))
    (is (= 34 (count (set (map :slug posts)))))
    (is (every? #(re-matches #"[a-z0-9]+(-[a-z0-9]+)*" (:slug %)) posts))
    (is (= (cons nil (butlast (map :slug posts))) (map :prev posts)) "prev is the post before, as its slug, and nil for the first")
    (is (= (concat (rest (map :slug posts)) [nil]) (map :next posts)) "next is the post after, as its slug, and nil for the last")
    (is (every? #(fs/exists? (common/in-root (:source %))) posts))
    (is (= (manifest/read-index common/index-file) (mapv :source posts)) "the order is the order of INDEX.md")
    (is (= #{:n :slug :title :excerpt :pillar :series-order :prev :next :tags :meta-title :meta-description :source :words :blocks}
           (set (mapcat keys posts)))
        "a post holds the keys the contract names")
    (is (every? #(and (vector? (:tags %)) (seq (:tags %)) (every? string? (:tags %))) posts))
    (is (every? #(some #{(:pillar %)} (:tags %)) posts) "each post carries its pillar among its tags")
    (is (every? #(every? (fn [k] (and (string? (k %)) (not (str/blank? (k %))))) [:title :excerpt :meta-title :meta-description]) posts))
    (testing "the site"
      (is (= {:name "Raid Lab" :series "Beat 6:50" :base-url (manifest/base-url) :author "Dr. Thomas Ager" :language "en-GB"}
             (select-keys site [:name :series :base-url :author :language])))
      (is (= (:slug (first posts)) (:hub site)))
      (is (= (:excerpt (first posts)) (:description site)))
      (is (= "https://github.com/DrThomasAger/dragonwilds-speedrun" (:repository site))))
    (testing "the pillars"
      (is (= ["beat-650" "get-raid-ready" "the-route" "movement-tech" "practice" "data-and-the-record" "patch-watch"]
             (mapv :id pillars)))
      (is (= ["Start Here (series hub)" "Get Raid-Ready" "The Route, Split By Split" "Movement Tech"
              "Practice & Consistency" "Data & The Record" "Patch Watch"]
             (mapv :title pillars)))
      (is (every? #(and (string? (:description %)) (str/starts-with? (:description %) (:question %))) pillars))
      (is (= "How do zoops, dive cancels and flight actually work? Each movement primitive defined wiki-style, with the inputs, the finder and the clip."
             (:description (nth pillars 3))))
      (is (= (mapv #(parse-long (second %)) (re-seq #"(?m)^\| \d+ \|[^|]*\|[^|]*\| (\d+) \(" (common/read-text common/pillars-file)))
             (mapv (fn [pillar] (count (filter #(= (:id pillar) (:pillar %)) posts))) pillars))
          "each pillar holds as many posts as the Posts column of PILLARS.md says, 1, 6, 8, 6, 4, 6 and 3")
      (is (= 34 (reduce + (map (fn [pillar] (count (filter #(= (:id pillar) (:pillar %)) posts))) pillars)))
          "and every post names a pillar of the table")
      (is (= (map :pillar posts) (mapcat (fn [pillar] (map :pillar (filter #(= (:id pillar) (:pillar %)) posts))) pillars))
          "reading order goes through the pillars in their own order")
      (let [pillars-text (common/read-text common/pillars-file)]
        (is (every? #(str/includes? pillars-text (:question %)) pillars) "each question is in PILLARS.md word for word")
        (is (every? #(str/includes? pillars-text (str "**Promise:** " (:promise %))) (filter :promise pillars))
            "each promise is in PILLARS.md word for word")))))

(deftest every-block-is-as-the-contract-describes
  (let [posts  (:posts @series)
        blocks (mapcat :blocks posts)]
    (is (= 34 (count posts)))
    (doseq [post posts]
      (is (= (map #(format "b%03d" %) (range 1 (inc (count (:blocks post))))) (map :id (:blocks post)))
          (str (:slug post) ": the ids count b001, b002, b003"))
      (is (apply < (map :line (:blocks post))) (str (:slug post) ": the lines rise"))
      (is (= (:words post) (manifest/words-of (:blocks post))) (str (:slug post) ": words"))
      (is (pos? (:words post))))
    (is (every? #{:heading :paragraph :list :table :quote} (map :kind blocks)) "the posts use five of the contract's seven kinds")
    (is (every? #(and (string? (:text %)) (string? (:html %))) blocks))
    (is (every? #(= 2 (:level %)) (filter #(= :heading (:kind %)) blocks)))
    (is (every? #(and (boolean? (:ordered %)) (vector? (:items %)) (seq (:items %))
                      (every? (fn [item] (= #{:text :html} (set (keys item)))) (:items %)))
                (filter #(= :list (:kind %)) blocks)))
    (is (every? #(and (vector? (:header %)) (vector? (:rows %)) (seq (:rows %))
                      (every? (fn [row] (= (count (:header %)) (count row))) (:rows %))
                      (every? (fn [cell] (= #{:text :html} (set (keys cell)))) (apply concat (:header %) (:rows %))))
                (filter #(= :table (:kind %)) blocks)))
    (testing "the plain words of a block are its HTML without the tags"
      (is (empty? (remove #(= (str/trim (str/replace (:text %) #"\s+" " ")) (spaced (:html %))) blocks)))
      (is (empty? (remove #(= (:text %) (common/html->text (:html %))) (mapcat :items blocks))))
      (is (empty? (remove #(= (:text %) (common/html->text (:html %))) (mapcat #(apply concat (:header %) (:rows %)) blocks)))))
    (testing "the plain words hold no marks and no addresses"
      (is (empty? (filter #(re-find #"\*|`|\]\(|://|<[a-z/]" (:text %)) blocks))))
    (testing "the HTML holds only the tags the reader names, and href as its one attribute"
      (is (every? #{"h2" "p" "ul" "ol" "li" "table" "thead" "tbody" "tr" "th" "td" "blockquote" "strong" "em" "code" "a"}
                  (set (mapcat #(map second (re-seq #"</?([a-z0-9]+)" (:html %))) blocks))))
      (is (= #{"href"} (set (mapcat #(map second (re-seq #"\s([a-z-]+)=\"" (:html %))) blocks))))
      (is (every? #{"&amp;" "&lt;" "&gt;" "&quot;"} (set (mapcat #(re-seq #"&[a-z#0-9]+;" (:html %)) blocks)))))))

(deftest the-text-made-here-is-the-text-of-the-ghost-build
  (let [posts       (:posts @series)
        differences (for [post posts
                          :let [difference (first-difference (bare (html-of post)) (bare (get @ghost (:slug post) "")))]
                          :when difference]
                      (assoc difference :n (:n post) :slug (:slug post)))
        spaced-same (count (filter #(= (spaced (html-of %)) (spaced (get @ghost (:slug %) ""))) posts))
        html-same   (count (filter #(= (html-of %) (get @ghost (:slug %))) posts))]
    (println (str "Ghost comparison: " (count posts) " posts, " (- (count posts) (count differences))
                  " equal as text stripped of tags and white space, " spaced-same
                  " equal with white space kept as one space, " html-same " equal as HTML byte for byte"))
    (doseq [{:keys [n slug at here ghost]} differences]
      (println (str "  post " (format "%02d" n) " " slug " first differs at character " at ": here " (pr-str here) ", Ghost " (pr-str ghost))))
    (is (= (set (map :slug posts)) (set (keys @ghost))) "the Ghost import holds the same 34 posts")
    (is (empty? differences)
        (str "the plain text differs from content/blog/ghost-import.json in "
             (str/join ", " (map #(str "post " (format "%02d" (:n %)) " " (:slug %) " at character " (:at %)) differences))
             "; when a post was edited after the Ghost import was built, content/blog/tools/build_blog.py builds it again"))
    (is (= 34 spaced-same) "with each run of white space kept as one space, the text is still the same")
    (is (= 34 html-same) "the HTML itself is the Ghost build's, byte for byte, so every mark and every address sits where Ghost has it")))

(deftest the-plain-words-are-the-markdown-with-its-marks-taken-off
  ;; A second reading that owes nothing to the Ghost build or to the reader: the marks are
  ;; taken off each line of the Markdown with plain replacements, and the characters left
  ;; are the characters of the blocks' :text, so no word of a post is changed, dropped or added.
  (doseq [post (:posts @series)]
    (let [body     (second (re-matches #"(?s)---\n.*?\n---\n(.*)" (str/replace (common/read-text (common/in-root (:source post))) "\r\n" "\n")))
          unmarked (->> (str/split-lines (manifest/without body))
                        (remove #(re-matches #"<!-- /?series-nav -->|\|(-+\|)+" %))
                        (map #(-> %
                                  (str/replace #"^(## |- |\d+\. |> )" "")
                                  (str/replace #"\[([^\]]*)\]\([^)]*\)" "$1")
                                  (str/replace #"\*+|`" "")))
                        (map #(if (str/starts-with? % "|") (str/replace % "|" " ") %))
                        (str/join " "))
          squeeze  (fn [text] (str/replace text #"\s+" ""))]
      (is (true? (= (squeeze unmarked) (squeeze (str/join " " (map :text (:blocks post))))))
          (str (:slug post) ": the plain words differ from the Markdown of the post")))))

(deftest the-marks-counted-here-are-the-marks-of-the-ghost-build
  (let [here  (str/join "\n" (map html-of (:posts @series)))
        there (str/join "\n" (vals @ghost))
        count-of (fn [html] (into (sorted-map) (frequencies (map second (re-seq #"<([a-z0-9]+)" html)))))]
    (println (str "Marks counted here: " (str/join ", " (map (fn [[tag n]] (str tag " " n)) (count-of here)))))
    (is (= (count-of there) (count-of here)) "each tag is here as many times as in the Ghost build")))

(deftest every-link-address-of-the-posts-is-in-the-html-exactly
  (doseq [post (:posts @series)]
    (let [body     (second (re-matches #"(?s)---\n.*?\n---\n(.*)" (str/replace (common/read-text (common/in-root (:source post))) "\r\n" "\n")))
          written  (map second (re-seq #"\]\(([^)]*)\)" body))
          in-html  (map #(common/html->text (second %)) (re-seq #"<a href=\"([^\"]*)\">" (html-of post)))]
      (is (seq written) (str (:slug post) " holds links"))
      (is (= written in-html) (:slug post)))))

(deftest placeholders-mark-their-blocks-as-waiting
  (let [posts   (:posts @series)
        waiting (for [post posts, block (:blocks post) :when (:waiting block)] [(:n post) block])
        index   (common/read-text common/index-file)
        marked  (set (map second (re-seq #"\(posts/(\d\d)-[^)]*\)[^\n]*waiting on data" index)))]
    (println (str "Waiting placeholders: " (count waiting) ", in posts " (str/join " and " (map #(format "%02d" (first %)) waiting))))
    (is (= marked (set (map #(format "%02d" (first %)) waiting)))
        "the posts that hold a waiting block are the posts INDEX.md marks as waiting on data")
    (is (= (count (re-seq #"\{\{" (str/join (map #(common/read-text (common/in-root (:source %))) posts)))) (count waiting))
        "every placeholder of the posts marks one block")
    (is (every? #(re-matches #"\{\{update when .*\}\}" (:text (second %))) waiting))
    (is (empty? (for [post posts, block (:blocks post) :when (and (not (:waiting block)) (re-find #"\{\{|\}\}" (:text block)))] (:id block)))
        "no other block holds two curly braces")))

(deftest the-series-navigation-is-marked-and-repeats-prev-and-next
  (let [posts (:posts @series)
        hub   (:slug (first posts))]
    (is (= (- (* 3 (count posts)) 2) (count (filter :nav (mapcat :blocks posts))))
        "each post has three lines of navigation, less the Previous of the first and the Next of the last")
    (doseq [post posts]
      (let [nav    (filter :nav (:blocks post))
            target (fn [label] (some #(when (str/starts-with? (:text %) label) (second (re-find #"href=\"/([^\"/]+)/\"" (:html %)))) nav))]
        (is (every? #(= :paragraph (:kind %)) nav))
        (is (= nav (take-last (count nav) (:blocks post))) (str (:slug post) ": the navigation closes the post"))
        (is (= (:prev post) (target "← Previous:")) (:slug post))
        (is (= (:next post) (target "Next →")) (:slug post))
        (is (= hub (target "Series index:")) (:slug post))))))

(deftest the-base-address-is-the-one-of-the-edition-unless-the-environment-gives-another
  (is (= "https://drthomasager.github.io/dragonwilds-speedrun/speedrunning-guide/" (manifest/base-url nil)))
  (is (= "https://drthomasager.github.io/dragonwilds-speedrun/speedrunning-guide/" (manifest/base-url "  ")))
  (is (= "https://example.org/joy/" (manifest/base-url "https://example.org/joy")))
  (is (= "https://example.org/joy/" (manifest/base-url "https://example.org/joy/")))
  (is (= "http://localhost:1717/" (manifest/base-url " http://localhost:1717 ")))
  (is (some? (stopped #(manifest/base-url "joy without an address"))))
  (is (some? (stopped #(manifest/base-url "/only/a/path/"))))
  (testing "the task takes it from GUIDE_BASE_URL"
    (let [program "(require 'guide.manifest) (println (guide.manifest/base-url))"
          run     (fn [env] (str/trim (:out (common/run-command [bb "-cp" (common/in-root "publish" "src") "-e" program] {:env env}))))]
      (is (= "https://example.org/wonder/" (run {"GUIDE_BASE_URL" "https://example.org/wonder"})))
      (is (= "https://drthomasager.github.io/dragonwilds-speedrun/speedrunning-guide/" (run {"GUIDE_BASE_URL" ""}))))))

(deftest the-public-form-holds-the-site-the-pillars-and-the-posts-without-blocks
  (let [public (manifest/public-form @series)
        text   (manifest/json-text @series)
        parsed (json/parse-string text)]
    (is (= ["site" "pillars" "posts"] (keys public)))
    (is (= ["name" "series" "baseUrl" "author" "language" "description" "hub" "repository"] (keys (public "site"))))
    (is (= 7 (count (public "pillars"))))
    (is (every? #(= ["id" "title" "description"] (keys %)) (public "pillars")))
    (is (= 34 (count (public "posts"))))
    (is (every? #(= ["n" "slug" "title" "excerpt" "pillar" "words"] (keys %)) (public "posts"))
        "each post holds its number, slug, title, excerpt, pillar and words")
    (is (= (map (juxt :n :slug :title :excerpt :pillar :words) (:posts @series))
           (map (juxt #(% "n") #(% "slug") #(% "title") #(% "excerpt") #(% "pillar") #(% "words")) (parsed "posts"))))
    (is (= public parsed) "the text of manifest.json reads back as the public form")
    (is (not (re-find #"blocks|<p>|b001" text)) "it holds no blocks")
    (is (str/ends-with? text "}\n"))
    (is (str/includes? text "\"baseUrl\": \"") "a key and its value are parted by a colon and one space")))

(deftest the-stage-writes-both-files-and-reads-a-post-again-only-when-it-changed
  (binding [common/*build-dir*  (str (fs/path @scratch "stage" "build"))
            common/*public-dir* (str (fs/path @scratch "stage" "public"))]
    (let [first-run  (manifest/make!)
          edn-bytes  (common/read-text (common/manifest-file))
          json-bytes (common/read-text (common/public-path "manifest.json"))]
      (is (= {:fresh 34 :kept 0 :wrote {:edn true :json true}} (dissoc first-run :manifest)))
      (is (= (common/edn-text @series) edn-bytes) "manifest.edn is the manifest, laid out the one steady way")
      (is (= (manifest/json-text @series) json-bytes))
      (is (= @series (common/manifest)) "guide.common reads back what the stage wrote")
      (is (= "what-is-a-zoop" (:slug (common/post-of (common/manifest) "what-is-a-zoop"))))
      (is (nil? (common/post-of (common/manifest) "moonbeam-1717")))
      (testing "a second run reads no post again and changes no byte"
        (let [second-run (manifest/make!)]
          (is (= {:fresh 0 :kept 34 :wrote {:edn false :json false}} (dissoc second-run :manifest)))
          (is (= @series (:manifest second-run)))
          (is (= edn-bytes (common/read-text (common/manifest-file))))
          (is (= json-bytes (common/read-text (common/public-path "manifest.json"))))))
      (testing "a post whose remembered hash differs is read again, alone"
        (let [source (:source (nth (:posts @series) 22))]
          (common/remember! :manifest source (common/hash-of "an older sunbeam"))
          (let [third-run (manifest/make!)]
            (is (= {:fresh 1 :kept 33 :wrote {:edn false :json false}} (dissoc third-run :manifest)))
            (is (= @series (:manifest third-run))))
          (is (= {:fresh 0 :kept 34} (select-keys (manifest/make!) [:fresh :kept])))))
      (testing "the task prints the numbers of the series"
        (let [numbers  (manifest/tally @series)
              printed  (with-out-str (#'manifest/report first-run))
              in-ghost (fn [tag] (count (re-seq (re-pattern (str "<" tag ">")) (str/join (vals @ghost)))))
              kinds    {:heading   (in-ghost "h2")
                        :paragraph (- (in-ghost "p") (in-ghost "blockquote"))
                        :list      (+ (in-ghost "ul") (in-ghost "ol"))
                        :table     (in-ghost "table")
                        :quote     (in-ghost "blockquote")
                        :code      0
                        :image     0}]
          (is (= 34 (:posts numbers)))
          (is (= kinds (:kinds numbers)) "each kind of block is counted as often as the Ghost build has its tag")
          (is (= (:blocks numbers) (reduce + (vals (:kinds numbers)))))
          (is (= (:words numbers) (reduce + (map :words (:posts @series)))))
          (is (= (reduce + (map #(manifest/count-words (common/html->text %)) (vals @ghost)))
                 (+ (:words numbers) (:nav-words numbers) (:held-words numbers)))
              "the words a reader is given, the words of the navigation and the words of the placeholders are all the words of the Ghost build")
          (doseq [line ["posts 34, read 34, unchanged since the last run 0"
                        (str "blocks " (:blocks numbers) ", of which " (:nav-blocks numbers) " are series navigation")
                        (str "words " (:words numbers) ", and " (:nav-words numbers) " more in series navigation and " (:held-words numbers) " in waiting placeholders")
                        (str "waiting placeholders " (reduce + (map :blocks (:waiting numbers))))
                        (str "block kinds: " (str/join ", " (map (fn [kind] (str (name kind) " " (kinds kind)))
                                                                  [:heading :paragraph :list :table :quote :code :image])))]]
            (is (str/includes? printed line) line))
          (doseq [{:keys [n slug]} (:waiting numbers)]
            (is (str/includes? printed (str "post " (format "%02d" n) " " slug)) "the run says in which posts the placeholders wait")))))
    (testing "without a manifest, guide.common says in one sentence what to run"
      (binding [common/*build-dir* (str (fs/path @scratch "stage" "empty-build"))]
        (is (= "publish/build/manifest.edn is not written yet. Run bb guide:manifest first."
               (try (common/manifest) (catch clojure.lang.ExceptionInfo e (ex-message e)))))))))

(deftest a-stop-ends-the-task-with-one-sentence-and-1
  (let [program (str "(require 'guide.manifest)"
                     "(with-redefs [guide.manifest/make! (fn [] (throw (ex-info \"joy/22-sunbeam.md line 44: a moonbeam\" {:stop true})))]"
                     "  (guide.manifest/-main))")
        answer  (common/run-command [bb "-cp" (common/in-root "publish" "src") "-e" program])]
    (is (= 1 (:exit answer)))
    (is (= "joy/22-sunbeam.md line 44: a moonbeam\n" (:err answer)))
    (is (= "" (:out answer)))))

(deftest the-files-on-disk-are-the-posts-as-they-are-now
  (let [edn-file  (common/manifest-file)
        json-file (common/public-path "manifest.json")]
    (if (fs/exists? edn-file)
      (is (= (common/hash-of @series) (common/hash-of (common/read-edn edn-file)))
          "publish/build/manifest.edn is older than the posts; bb guide:manifest writes it again")
      (println "publish/build/manifest.edn is not written yet, so it was not compared"))
    (if (fs/exists? json-file)
      (is (true? (= (manifest/json-text @series) (common/read-text json-file)))
          "speedrunning-guide/manifest.json is older than the posts; bb guide:manifest writes it again")
      (println "speedrunning-guide/manifest.json is not written yet, so it was not compared"))))

;; ---------------------------------------------------------------------------------------
;; bb.edn and .gitignore

(def ^:private stages ["manifest" "script" "speech" "captions" "video" "pages" "feeds" "check"])

(deftest bb-edn-holds-the-lab-task-unchanged-and-the-tasks-of-the-guide
  (let [config (edn/read-string (common/read-text (common/in-root "bb.edn")))
        tasks  (:tasks config)]
    (is (= ["publish/src" "publish/test"] (:paths config)))
    (is (= '{:doc "Run the app with the Claude panel, live game feed and REPL (http://localhost:5180)"
             :task (load-file "scripts/bridge.clj")}
           (get tasks 'lab))
        "the lab task is as it was")
    (is (= (set (concat ['lab 'guide 'guide:test :init] (map #(symbol (str "guide:" %)) stages))) (set (keys tasks))))
    (doseq [stage stages]
      (is (= (list 'stage stage) (:task (get tasks (symbol (str "guide:" stage))))) (str "guide:" stage " calls the -main of guide." stage))
      (is (string? (:doc (get tasks (symbol (str "guide:" stage)))))))
    (is (= '(stage "common") (:task (get tasks 'guide:test))) "guide:test calls the -main of guide.common, which runs the tests")
    (is (= "run-tests" (some-> (resolve 'guide.common/-main) meta :doc (->> (re-find #"run-tests")))))
    (is (= ["manifest" "script" "speech" "captions" "video" "feeds" "pages" "check"]
           (first (filter #(and (vector? %) (every? string? %)) (tree-seq coll? seq (:task (get tasks 'guide))))))
        "guide runs manifest, script, speech, captions, video, feeds, pages and check in that order")))

(deftest a-task-whose-namespace-is-not-written-says-so-and-exits-with-1
  (let [folder (str (fs/create-dirs (fs/path @scratch "empty-repository")))
        _      (fs/copy (common/in-root "bb.edn") (fs/path folder "bb.edn") {:replace-existing true})
        run    (fn [& words] (common/run-command (cons bb words) {:dir folder}))]
    (testing "in a folder that holds bb.edn and no stage"
      (doseq [stage stages]
        (is (= {:exit 1 :out (str "The stage guide." stage " is not written yet.\n") :err ""}
               (run (str "guide:" stage)))))
      (is (= {:exit 1 :out "The stage guide.common is not written yet.\n" :err ""} (run "guide:test")))
      (let [whole (run "guide")]
        (is (= 1 (:exit whole)))
        (is (= ["bb guide:manifest"
                "The stage guide.manifest is not written yet."
                "bb guide stops here, since guide:manifest ended with 1."]
               (str/split-lines (:out whole))))))
    (testing "in this repository, bb lists the lab task and every task of the guide"
      (let [listed (:out (common/run-command [bb "tasks"] {:dir common/root}))]
        (is (every? #(str/includes? listed %) (concat ["lab " "guide:test " "guide "] (map #(str "guide:" % " ") stages))))))))

(deftest git-leaves-the-working-folder-out
  (is (some #{"publish/build/"} (str/split-lines (common/read-text (common/in-root ".gitignore")))))
  (let [answer (common/run-command ["git" "check-ignore" "publish/build/manifest.edn"] {:dir common/root})]
    (when (not= 127 (:exit answer))
      (is (= 0 (:exit answer)) "git ignores publish/build")
      (is (= 1 (:exit (common/run-command ["git" "check-ignore" "speedrunning-guide/manifest.json"] {:dir common/root})))
          "and keeps the public folder"))))
