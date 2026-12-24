(ns guide.check-test
  "Tests of the Verification Suite.

  Each uses a little public folder made up here, two posts of a made-up series with four
  seconds of sound and one plain picture each, in a folder of its own inside the scratch
  folder. The check passes that folder as it is. Then one thing at a time is spoiled in a
  copy of it, and the test proves which checks name it, and that no other check fails.

  The words a test must not find in the repository, such as an email address, are put
  together from parts, so none of them stands in this file."
  (:require [babashka.fs :as fs]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [guide.check :as check]
            [guide.common :as common]))

(def ^:private scratch
  (delay (let [parent (common/scratch-dir)]
           (fs/create-dirs parent)
           (str (fs/create-temp-dir {:dir parent :prefix "check-test-"})))))

(use-fixtures :once
  (fn [tests]
    (tests)
    (when (realized? scratch)
      (fs/delete-tree @scratch))))

;; ---------------------------------------------------------------------------------------
;; A little guide

(def ^:private lantern "a-lantern-of-22-lights")
(def ^:private sunbeam "a-sunbeam-of-1111-colours")
(def ^:private slugs [lantern sunbeam])
(def ^:private base "https://light.example/little/")

(def ^:private manifest
  {:site  {:name "LITTLE LIGHT" :series "Shine 7:17" :base-url base}
   :posts (mapv (fn [slug] {:slug slug}) slugs)})

(defn- page
  [slug]
  (str "<!doctype html>\n<html lang=\"en-GB\">\n<head>\n"
       "<link rel=\"icon\" href=\"data:,\">\n"
       "<link rel=\"canonical\" href=\"" base slug "/\">\n"
       "<meta property=\"og:url\" content=\"" base slug "/\">\n"
       "<link rel=\"stylesheet\" href=\"../brand.css\">\n<link rel=\"stylesheet\" href=\"../guide.css\">\n"
       "<script type=\"application/ld+json\">\n{\n  \"url\" : \"" base "audio/" slug ".mp3\"\n}\n</script>\n</head>\n<body>\n"
       "<p><a href=\"../index.html#lights\">Back to all lights</a></p>\n<h1 id=\"title\">A light</h1>\n"
       "<audio controls src=\"../audio/" slug ".mp3\"></audio>\n"
       "<video controls src=\"../video/" slug ".mp4\" poster=\"../video/" slug ".jpg\">\n"
       "<track kind=\"captions\" src=\"../video/" slug ".vtt\">\n</video>\n"
       "<p>The light of <a href=\"https://stars.example/717\">a star</a>, by @SunbeamOf44.</p>\n"
       "<p><a href=\"../video/" slug ".mp4#t=2.2\" data-t=\"2.2\">0:02</a></p>\n"
       "<script>\ndocument.title;\n</script>\n</body>\n</html>\n"))

(def ^:private index
  (str "<!doctype html>\n<html lang=\"en-GB\">\n<head>\n"
       "<link rel=\"canonical\" href=\"" base "\">\n<meta property=\"og:url\" content=\"" base "\">\n"
       "<link rel=\"stylesheet\" href=\"brand.css\">\n</head>\n<body>\n<h1>Lights</h1>\n<ul id=\"lights\">\n"
       (str/join (map #(str "<li><a href=\"" % "/index.html\">A light</a></li>\n") slugs))
       "</ul>\n<p><a href=\"feed.xml\">The feed</a> and <a href=\"podcast.xml\">the podcast</a></p>\n"
       "<p><a href=\"../index.html\">One folder up</a></p>\n</body>\n</html>\n"))

(def ^:private captions
  "WEBVTT\n\nu001\n00:00:00.000 --> 00:00:01.700\nA lantern\n\nu002\n00:00:02.200 --> 00:00:04.000\nshines &amp; glows\n")

(defn- item [bytes slug]
  (str "<item><title>A light</title><link>" base slug "/</link><description>It glows</description>"
       "<content:encoded><![CDATA[<p><a href=\"" base sunbeam "/\">A sunbeam</a> and <a href=\"https://stars.example/717\">a star</a></p>]]></content:encoded>"
       (when bytes (str "<enclosure url=\"" base "audio/" slug ".mp3\" length=\"" (bytes slug) "\" type=\"audio/mpeg\"/>"))
       "</item>"))

(defn- rss [bytes]
  (str "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
       "<rss version=\"2.0\" xmlns:content=\"http://purl.org/rss/1.0/modules/content/\"><channel><link>" base "</link>"
       (str/join (map #(item bytes %) slugs)) "</channel></rss>\n"))

(def ^:private sitemap
  (str "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
       "<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\" xmlns:video=\"http://www.google.com/schemas/sitemap-video/1.1\">"
       "<url><loc>" base "</loc></url>"
       (str/join (map #(str "<url><loc>" base % "/</loc><video:video><video:thumbnail_loc>" base "video/" % ".jpg</video:thumbnail_loc>"
                            "<video:content_loc>" base "video/" % ".mp4</video:content_loc></video:video></url>") slugs))
       "</urlset>\n"))

(defn- ffmpeg! [& words]
  (let [{:keys [exit err]} (common/run-command (concat ["ffmpeg" "-v" "error" "-y"] words))]
    (when-not (zero? exit) (throw (ex-info err {})))))

(defn- sound! [seconds & more]
  (apply ffmpeg! (concat ["-f" "lavfi" "-i" (str "anoisesrc=d=" seconds ":a=0.1:r=22050:seed=44") "-ac" "1" "-ar" "22050" "-b:a" "32k"] more)))

(defn- picture! [size file]
  (ffmpeg! "-f" "lavfi" "-i" (str "color=c=0x336655:s=" size) "-frames:v" "1" file))

(def ^:private whole
  "The little guide with nothing wrong in it, {:public :build}, made once."
  (delay
    (let [public (str (fs/path @scratch "whole"))
          build  (str (fs/path @scratch "build"))
          at     (fn [rel] (str (fs/path public rel)))
          write  (fn [rel text] (common/write-text! (at rel) text))
          [one :as each] slugs]
      (fs/create-dirs (at "audio"))
      (fs/create-dirs (at "video"))
      (sound! 4 (at (str "audio/" one ".mp3")))
      (ffmpeg! "-f" "lavfi" "-i" "color=c=0x336655:s=1280x720:r=5:d=4" "-i" (at (str "audio/" one ".mp3")) "-map" "0:v" "-map" "1:a"
               "-c:v" "libx264" "-preset" "ultrafast" "-pix_fmt" "yuv420p" "-c:a" "aac" "-b:a" "32k" "-ac" "1" "-movflags" "+faststart"
               (at (str "video/" one ".mp4")))
      (picture! "1280x720" (at (str "video/" one ".jpg")))
      (picture! "3000x3000" (at "cover.jpg"))
      (doseq [file ["audio/%s.mp3" "video/%s.mp4" "video/%s.jpg"]]
        (fs/copy (at (format file one)) (at (format file sunbeam))))
      (doseq [slug each]
        (write (str slug "/index.html") (page slug))
        (write (str "video/" slug ".vtt") captions)
        (common/write-edn! (fs/path build "timing" (str slug ".edn"))
                           {:slug slug :duration 4.0 :utterances [{:id "u001" :start 0.0 :end 1.7} {:id "u002" :start 2.2 :end 4.0}]}))
      (common/write-edn! (fs/path build "manifest.edn") manifest)
      (write "index.html" index)
      (write "feed.xml" (rss nil))
      (write "podcast.xml" (rss (fn [slug] (fs/size (at (str "audio/" slug ".mp3"))))))
      (write "sitemap.xml" sitemap)
      (write "brand.css" "body { color: green; }\n")
      (write "guide.css" "h1 { color: gold; }\n")
      (write "manifest.json" "{\n  \"posts\" : 2\n}\n")
      {:public public :build build})))

(defn- copy-of-it
  "A copy of the little guide for one test to spoil."
  []
  (let [to (str (fs/create-temp-dir {:dir @scratch :prefix "copy-"}))]
    (fs/copy-tree (:public @whole) to {:replace-existing true})
    to))

(defn- judged [public]
  (binding [common/*build-dir* (:build @whole)]
    (check/check-folder manifest public)))

(defn- spoiled
  "The faults the check finds once f has spoiled a copy, {name-of-the-check faults}. f is
  given a function from a place in the copy to its location."
  [f]
  (let [copy (copy-of-it)]
    (try
      (f (fn [rel] (str (fs/path copy rel))))
      (into {} (for [{:keys [name faults]} (judged copy) :when (seq faults)] [name (vec faults)]))
      (finally (fs/delete-tree copy)))))

(defn- change [at rel from to]
  (let [text (common/read-text (at rel))]
    (assert (str/includes? text from) (str rel " has no " from))
    (common/write-text! (at rel) (str/replace-first text from to))))

(defn- named-once?
  "True when the checks that failed are those wanted and each names what it should."
  [found wanted]
  (and (= (set (keys wanted)) (set (keys found)))
       (every? (fn [[k words]] (some #(str/includes? % words) (found k))) wanted)))

;; ---------------------------------------------------------------------------------------
;; The tests

(deftest a-guide-with-nothing-wrong-passes-every-check
  (let [found (judged (:public @whole))]
    (is (= ["files" "lengths" "formats" "sizes" "feeds" "links" "players" "other sites" "placeholders" "private" "names"] (map :name found)))
    (doseq [{:keys [name faults]} found]
      (is (empty? faults) name))
    (testing "the numbers are those of the little guide"
      (let [says (into {} (map (juxt :name :says)) found)]
        (is (= "posts 2, pages 2, MP3 files 2, MP4 files 2, captions files 2, posters 2, files of the whole guide 8 of 8, other files 0" (says "files")))
        (is (str/starts-with? (says "lengths") "posts measured 2 of 2"))
        (is (str/includes? (says "formats") "WebVTT 2 of 2 with 4 cues"))
        (is (str/includes? (says "feeds") "well formed 3 of 3, feed.xml items 2, podcast.xml items 2 with an MP3, sitemap.xml addresses 3 and videos 2"))
        (is (str/includes? (says "links") "pages 3, relative addresses that lead to their file 22 of 22"))
        (is (str/includes? (says "links") "posts and feeds the index leads to 4 of 4"))
        (is (str/includes? (says "other sites") "from another site 0, inline scripts 2 in 3 pages"))))
    (testing "every line is an ordinary sentence of one line with no long dash"
      (doseq [line (mapcat check/lines-of found)]
        (is (not (re-find #"[\r\n—–]" line)) line)))))

(deftest a-missing-mp3-and-a-broken-link-are-named
  (let [mp3   (str "audio/" lantern ".mp3")
        found (spoiled (fn [at]
                         (fs/delete (at mp3))
                         (change at (str sunbeam "/index.html") "../index.html#lights" "../a-moonbeam/index.html")))]
    (is (= [(str mp3 " is not there")] (found "files")))
    (is (some #(= (str sunbeam "/index.html: \"../a-moonbeam/index.html\" leads to no file") %) (found "links")))
    (is (some #(= (str lantern "/index.html: \"../" mp3 "\" leads to no file") %) (found "links")))
    (is (= #{"files" "lengths" "formats" "feeds" "links" "players"} (set (keys found))))))

(deftest one-fault-is-named-by-the-check-it-belongs-to
  (doseq [[what wanted f]
          [["a file no stage makes" {"files" "video/a-lantern.mp4.part-44 is there and is no file of the guide"}
            (fn [at] (common/write-text! (at "video/a-lantern.mp4.part-44") "half"))]
           ["an MP3 a second longer than its video" {"lengths" "0.9" "feeds" "is said to have"}
            (fn [at] (sound! 4.9 (at (str "audio/" lantern ".mp3"))))]
           ["captions that end early" {"lengths" (str "video/" lantern ".vtt ends at 3.000 seconds")}
            (fn [at] (change at (str "video/" lantern ".vtt") "00:00:04.000" "00:00:03.000"))]
           ["an MP3 in stereo" {"formats" "the number of channels is 2 and should be 1"}
            (fn [at] (ffmpeg! "-f" "lavfi" "-i" "anoisesrc=d=4:a=0.1:r=22050:seed=44" "-ac" "2" "-ar" "22050" "-b:a" "32k" (at (str "audio/" lantern ".mp3"))))]
           ["a video with its moov atom at the end" {"formats" "the first of moov and mdat is \"mdat\""}
            (fn [at] (ffmpeg! "-i" (str (fs/path (:public @whole) "video" (str lantern ".mp4"))) "-c" "copy" (at (str "video/" lantern ".mp4"))))]
           ["a video that is no video" {"formats" "ffprobe cannot read it" "lengths" "posts not measured 1"}
            (fn [at] (common/write-text! (at (str "video/" lantern ".mp4")) "a sunbeam"))]
           ["a poster of another size" {"formats" "the width is 640 and should be 1280"}
            (fn [at] (picture! "640x360" (at (str "video/" lantern ".jpg"))))]
           ["captions with a broken time" {"formats" "1 of its times are not well formed"}
            (fn [at] (change at (str "video/" lantern ".vtt") "00:00:00.000" "0:0:0"))]
           ["captions without their first line" {"formats" "the first line is not WEBVTT"}
            (fn [at] (change at (str "video/" lantern ".vtt") "WEBVTT" "WEB"))]
           ["an empty style file" {"sizes" "guide.css is empty"}
            (fn [at] (common/write-text! (at "guide.css") ""))]
           ["a feed that is not well formed" {"feeds" "feed.xml is not well formed"}
            (fn [at] (change at "feed.xml" "</item>" ""))]
           ["a feed with an address of no file" {"feeds" (str "sitemap.xml: " base "a-moonbeam/ leads to no file")}
            (fn [at] (change at "sitemap.xml" (str base lantern "/<") (str base "a-moonbeam/<")))]
           ["a feed with the address of another site" {"feeds" "podcast.xml: https://other.example/ is outside the public address"}
            (fn [at] (change at "podcast.xml" (str "<link>" base "</link>") "<link>https://other.example/</link>"))]
           ["an article in a feed with a relative link" {"feeds" "\"/a-moonbeam/\" inside an article is no full address"}
            (fn [at] (change at "feed.xml" (str "<a href=\"" base sunbeam "/\"") "<a href=\"/a-moonbeam/\""))]
           ["a podcast that lacks a post" {"feeds" "podcast.xml: enclosures 1, where there are 2"}
            (fn [at] (change at "podcast.xml" "<enclosure " "<e "))]
           ["a link to a place that is not on the page" {"links" "\"../index.html#stars\" names a place that index.html does not have"}
            (fn [at] (change at (str lantern "/index.html") "#lights" "#stars"))]
           ["a link from the root of the server" {"links" "\"/index.html\" starts at the root of the server"}
            (fn [at] (change at (str lantern "/index.html") "../index.html#lights" "/index.html"))]
           ["a link inside the guide written in full" {"links" "is written in full"}
            (fn [at] (change at (str lantern "/index.html") "../index.html#lights" base))]
           ["a page that says it is another" {"links" "the canonical address is"}
            (fn [at] (change at (str lantern "/index.html") (str base lantern "/") base))]
           ["an index without one of its posts" {"links" (str "index.html does not lead to " sunbeam "/index.html")}
            (fn [at] (change at "index.html" (str "href=\"" sunbeam) (str "href=\"" lantern)))]
           ["a page made before its video" {"players" (str lantern "/index.html does not offer its own video, captions, poster")}
            (fn [at] (common/write-text! (at (str lantern "/index.html")) (str/replace (page lantern) #"(?s)<video.*?</video>\n" "")))]
           ["a page with the audio of another post" {"players" (str lantern "/index.html does not offer its own audio")}
            (fn [at] (change at (str lantern "/index.html") (str "src=\"../audio/" lantern) (str "src=\"../audio/" sunbeam)))]
           ["a picture from another site" {"other sites" "loads https://other.example/star.png from another site"}
            (fn [at] (change at "index.html" "<h1>" "<img src=\"https://other.example/star.png\"><h1>"))]
           ["a font from another site" {"other sites" "guide.css loads https://other.example/letters.css from another site"}
            (fn [at] (common/write-text! (at "guide.css") "@import \"https://other.example/letters.css\";\n"))]
           ["a script that keeps something" {"other sites" "keeps something about a reader"}
            (fn [at] (change at (str lantern "/index.html") "document.title" "document.cookie"))]
           ["a placeholder" {"placeholders" (str "video/" lantern ".vtt line 9 has two curly braces side by side")}
            (fn [at] (change at (str "video/" lantern ".vtt") "shines" "{{shines}}"))]
           ["an email address" {"private" "index.html line 15 has an email address"}
            (fn [at] (change at "index.html" "<p><a href=\"../index.html\"" (str "<p>sunbeam" "@" "light.example <a href=\"../index.html\"")))]
           ["a location on a drive" {"private" "manifest.json line 2 has a location on a drive"}
            (fn [at] (change at "manifest.json" "2" (str "\"D" ":\\\\Light\"")))]
           ["a location in a home folder" {"private" "brand.css line 1 has a location in a home folder"}
            (fn [at] (common/write-text! (at "brand.css") (str "/* /home" "/lantern/a.css */\n")))]
           ["the word that opens an account" {"private" (str "feed.xml line 2 has the word pass" "word")}
            (fn [at] (change at "feed.xml" "It glows" (str "The Pass" "word is light")))]
           ["the name of the vault, in the tags of an MP3" {"private" "in its tags" "feeds" "is said to have"}
            (fn [at] (ffmpeg! "-i" (str (fs/path (:public @whole) "audio" (str lantern ".mp3"))) "-c" "copy" "-metadata" (str "comment=from sangha" "-vault")
                              (at (str "audio/" lantern ".mp3"))))]]]
    (testing what
      (let [found (spoiled f)]
        (is (named-once? found wanted) (pr-str found))))))

(deftest a-private-word-is-not-printed
  (let [address (str "sunbeam" "@" "light.example")
        found   (spoiled (fn [at] (change at "index.html" "<h1>" (str "<p>" address "</p><h1>"))))]
    (is (seq (found "private")))
    (is (not-any? #(str/includes? % address) (mapcat val found)))))

(deftest ordinary-words-are-not-private
  (doseq [text ["https://light.example/717" "by @SunbeamOf44 at 7:01" "1:45: a zoop" "a drive of 44 metres and I drive on"
                "https://www.youtube.com/@LanternOf22" "press Q / E" "the split 6:50/7:01"]]
    (is (empty? (check/private-kinds text)) text))
  (doseq [text [(str "c" ":\\light") (str "D" ":/light") "the D drive" (str "file" "://light") (str "Sangha" " Vault")]]
    (is (seq (check/private-kinds text)) text)))

(deftest a-site-without-an-address-has-no-feeds-and-names-no-address
  (let [quiet (update manifest :site dissoc :base-url)
        feeds ["feed.xml" "podcast.xml" "sitemap.xml"]
        judge (fn [spoil]
                (let [copy (copy-of-it)
                      at   (fn [rel] (str (fs/path copy rel)))]
                  (try
                    (doseq [file (cons "index.html" (map #(str % "/index.html") slugs))]
                      (common/write-text! (at file) (-> (common/read-text (at file))
                                                        (str/replace #"<link rel=\"canonical\"[^>]*>\n|<meta property=\"og:url\"[^>]*>\n|(?s)<script type=.*?</script>\n" "")
                                                        (str/replace #"<p><a href=\"feed.xml\">.*?</p>\n" ""))))
                    (doseq [file feeds] (fs/delete (at file)))
                    (spoil at)
                    (binding [common/*build-dir* (:build @whole)]
                      (into {} (map (juxt :name identity)) (check/check-folder quiet copy)))
                    (finally (fs/delete-tree copy)))))
        failed (fn [found] (into {} (for [[k {:keys [faults]}] found :when (seq faults)] [k faults])))
        good   (judge (fn [_]))]
    (is (= {} (failed good)))
    (is (= "none, since the site has no address yet" (:says (good "feeds"))))
    (is (str/includes? (:says (good "files")) "files of the whole guide 5 of 5, other files 0"))
    (testing "a page that names an address all the same is a fault, and so is a feed"
      (is (named-once? (failed (judge (fn [at] (change at "index.html" "</head>" (str "<link rel=\"canonical\" href=\"" base "\">\n</head>")))))
                       {"links" "index.html: the canonical address is"}))
      (is (named-once? (failed (judge (fn [at] (common/write-text! (at "feed.xml") "<rss/>"))))
                       {"files" "feed.xml is there and is no file of the guide"})))))

(deftest a-name-of-another-site-is-found-and-not-printed
  (let [file (str (fs/path @scratch "names of another site.txt"))]
    (common/write-text! file "Moonlight\n\n Silver Lantern \nMoonlight\n")
    (is (= ["Sunbeam" "Moonlight" "Silver Lantern"] (check/never-names {:never ["Sunbeam"]} file)))
    (is (= ["Sunbeam"] (check/never-names {:never ["Sunbeam"]} nil)))
    (is (= [] (check/never-names {} "")))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"which is not there" (check/never-names {} (str file ".gone")))))
  (let [names ["Moonlight" "Silver Lantern"]
        judge (fn [survey] (:faults (check/check-names (merge {:files [] :texts {} :probes {}} survey) names)))]
    (is (= [] (judge {:files ["moonlights.html"] :texts {"a.html" "The moonlights of a silver  mooring, silverlantern"}}))
        "a part of a longer word is another word")
    (is (= ["a.html line 2 has name 1 of those this site may not have"] (judge {:texts {"a.html" "Light\nby MOONLIGHT."}})))
    (is (= ["a.html line 1 has name 2 of those this site may not have"] (judge {:texts {"a.html" "a silver\nlantern"}})))
    (is (= ["the name of silver-lantern/index.html has name 2 of those this site may not have"] (judge {:files ["silver-lantern/index.html"]})))
    (is (= ["audio/a.mp3 in its tags has name 1 of those this site may not have"]
           (judge {:probes {"audio/a.mp3" {:format {:tags {:artist "Moonlight"}} :streams []}}})))))

(deftest the-results-of-the-tests-are-read
  (let [good (check/read-results 0 "Ran 22 tests\n\nguide.lantern-test: 22 tests, 44 assertions, 0 failures, 0 errors\nguide.sunbeam-test: 2 tests, 7 assertions, 0 failures, 0 errors\nall 2 test namespaces: 24 tests, 51 assertions, 0 failures, 0 errors\n")]
    (is (= "namespaces 2, tests 24, assertions 51, failures 0, errors 0" (:says good)))
    (is (= ["lantern-test 22 tests, 44 assertions, 0 failures, 0 errors" "sunbeam-test 2 tests, 7 assertions, 0 failures, 0 errors"] (:lines good)))
    (is (empty? (:faults good))))
  (let [bad (check/read-results 1 "\nFAIL in (a-light-shines) (light_test.clj:44)\nexpected: 1\n\nguide.light-test: 1 tests, 1 assertions, 1 failures, 0 errors\nall 1 test namespaces: 1 tests, 1 assertions, 1 failures, 0 errors\n")]
    (is (= 1 (count (:faults bad))))
    (is (str/includes? (first (:faults bad)) "a-light-shines")))
  (is (= ["bb guide:test ended with 1: the lamp is out"] (:faults (check/read-results 1 "the lamp is out\n")))))

(deftest the-words-after-the-command-are-read
  (is (= {:tests true} (check/options [])))
  (is (= {:tests false} (check/options ["--without-tests"])))
  (is (= false (:tests (check/options ["--public" "light"])) (:tests (check/options ["--public=light"]))))
  (is (= (:public (check/options ["--public" "light"])) (:public (check/options ["--public=light"]))))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"was given --moon" (check/options ["--moon"])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"no folder after it" (check/options ["--public"]))))

(deftest the-command-ends-with-0-or-with-1
  (let [bb  (.orElse (.command (.info (java.lang.ProcessHandle/current))) "bb")
        run (fn [public]
              (common/run-command [bb "-cp" (common/in-root "publish" "src") "-e"
                                   (pr-str (list 'do '(require (quote [guide.check]) (quote [guide.common]))
                                                 (list 'binding ['guide.common/*build-dir* (:build @whole)]
                                                       (list 'guide.check/-main "--public" public))))]
                                  {:dir common/root}))
        good (run (:public @whole))
        copy (copy-of-it)
        _    (fs/delete (fs/path copy "cover.jpg"))
        bad  (run copy)]
    (is (= 0 (:exit good)) (:err good))
    (is (str/includes? (:out good) "checks 11, passed 11, failed 0"))
    (is (= 1 (:exit bad)))
    (is (str/includes? (:out bad) "failed files: "))
    (is (str/includes? (:out bad) "  fault: cover.jpg is not there"))
    (is (= 1 (:exit (run (str (fs/path @scratch "no-such-light"))))))))
