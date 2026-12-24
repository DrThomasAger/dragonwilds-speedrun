(ns guide.feeds-test
  "Tests of Feeds And Discovery.

  Two kinds of test are here. The first kind builds a public folder of its own in the
  scratch folder, with a little series of three posts and silent media made by ffmpeg: one
  post with everything, one with its narration alone and one with nothing. It shows the
  stage right with and without videos. The second kind reads the 34 posts and v1ct0r10u5 as
  they lie on disk, with one reading of media.edn for the whole run, since other stages
  write that file.

  The XML is read by the parser of the machine, which refuses a file that is not well
  formed. Tests that write use a folder of their own inside the scratch folder and take it
  away again."
  (:require [babashka.fs :as fs]
            [cheshire.core :as json]
            [clojure.data.xml :as xml]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [guide.common :as common]
            [guide.feeds :as feeds]
            [guide.pages :as pages])
  (:import [java.time Duration Instant]))

;; ---------------------------------------------------------------------------------------
;; What the tests share

(def ^:private scratch
  (delay (let [parent (common/scratch-dir)]
           (fs/create-dirs parent)
           (str (fs/create-temp-dir {:dir parent :prefix "feeds-test-"})))))

(def ^:private series (delay (common/manifest)))

(def ^:private media
  "The one reading of media.edn, used by every test of the 34 posts."
  (delay (common/media)))

(def ^:private published-now (delay (feeds/published)))

(use-fixtures :once
  (fn [tests]
    ;; Read before any test binds folders of its own, so all three are the real ones.
    (run! deref [series media published-now])
    (tests)
    (when (realized? scratch)
      (fs/delete-tree @scratch))))

(defn- in-scratch [& parts]
  (str (apply fs/path @scratch parts)))

(defn- times [pattern text] (count (re-seq pattern text)))

(defn- stopped
  "The sentence of the stop that f ran into, or nil when f ran on."
  [f]
  (try (f) nil
       (catch clojure.lang.ExceptionInfo e (when (:stop (ex-data e)) (ex-message e)))))

(defn- parsed
  "An XML text as plain maps {:tag :attrs :content}, read to its end, with the prefix this
  test gives each namespace before the name. A text that is not well formed throws."
  [text]
  (let [prefixes {"http://www.w3.org/2005/Atom"                        "atom"
                  "http://purl.org/rss/1.0/modules/content/"           "content"
                  "http://purl.org/dc/elements/1.1/"                   "dc"
                  "http://www.itunes.com/dtds/podcast-1.0.dtd"         "itunes"
                  "http://www.google.com/schemas/sitemap-video/1.1"    "video"
                  "http://www.sitemaps.org/schemas/sitemap/0.9"        nil}
        named    (fn [tag]
                   (let [[_ uri] (some->> (namespace tag) (re-matches #"xmlns\.(.*)"))
                         uri     (some-> uri (java.net.URLDecoder/decode "UTF-8"))]
                     (if-let [prefix (get prefixes uri)] (str prefix ":" (name tag)) (name tag))))
        plain    (fn plain [node]
                   (if (map? node)
                     {:tag (named (:tag node)) :attrs (into {} (:attrs node)) :content (mapv plain (:content node))}
                     node))]
    (plain (xml/parse-str text))))

(defn- children [node tag] (filter #(= tag (:tag %)) (:content node)))
(defn- child [node tag] (first (children node tag)))
(defn- words [node] (apply str (filter string? (:content node))))
(defn- text-of [node tag] (some-> (child node tag) words))

(defn- items [text] (children (child (parsed text) "channel") "item"))
(defn- places [text] (children (parsed text) "url"))

(defn- addresses-in-xml
  "Every address an XML file gives a reader to fetch: the text of the elements that hold one
  and the url and href of the others."
  [text]
  (let [holds #{"link" "guid" "url" "loc" "video:thumbnail_loc" "video:content_loc"}]
    (for [node  (tree-seq map? :content (parsed text))
          :when (map? node)
          found (concat (when (and (holds (:tag node)) (every? string? (:content node))) [(words node)])
                        (keep (:attrs node) [:url :href]))]
      found)))

(defn- file-of
  "The file of the public folder an address of the guide names, or nil when it does not
  begin with the base address or no file is there."
  [site address]
  (when (str/starts-with? address (:base-url site))
    (let [rel  (first (str/split (subs address (count (:base-url site))) #"#" 2))
          rel  (if (or (str/blank? rel) (str/ends-with? rel "/")) (str rel "index.html") rel)
          file (common/public-path rel)]
      (when (fs/regular-file? file) file))))

(defn- lost
  "The addresses that name no file of the guide."
  [site addresses]
  (vec (remove #(file-of site %) addresses)))

(defn- structured
  "The JSON-LD a page carries, each script of it read as JSON."
  [html]
  (mapv (comp json/parse-string second)
        (re-seq #"(?s)<script type=\"application/ld\+json\">(.*?)</script>" html)))

(def ^:private vocabulary "https://schema.org")

(defn- addresses-in-json
  "Every address in a value read from JSON, beside the vocabulary itself."
  [value]
  (filter #(and (string? %) (re-find #"^https?://" %) (not= vocabulary %))
          (tree-seq coll? #(if (map? %) (vals %) (seq %)) value)))

(defn- of-type [data type-name]
  (first (filter #(= type-name (get % "@type")) (get data "@graph"))))

(defn- types [data] (map #(get % "@type") (get data "@graph")))

(defn- seconds-of [iso] (.getSeconds (Duration/parse iso)))

(defn- bytes-of-all [folder]
  (into {} (for [rel ["feed.xml" "podcast.xml" "sitemap.xml" "cover.jpg"]]
             [rel (common/file-hash (str (fs/path folder rel)))])))

;; ---------------------------------------------------------------------------------------
;; A little series with silent media

(def ^:private little
  "Three posts with words that would break an XML file or a script were they not escaped."
  (let [post (fn [n slug title prev next html]
               {:n n :slug slug :title title :pillar "light" :series-order n :prev prev :next next
                :excerpt (str "The excerpt of " slug ", with 4 < 44 & \"joy\".")
                :meta-title (str "Meta title of " slug) :meta-description (str "Meta description of " slug " & more.")
                :source (str "content/blog/posts/0" n "-" slug ".md") :words 22 :tags []
                :blocks [{:id "b001" :kind :paragraph :text "" :html html}
                         {:id "b002" :kind :paragraph :text "" :html "<p>navigation 1717</p>" :nav true}]})]
    {:site    {:name "V1CT0R10U5" :series "Beat 6:50" :base-url "https://example.org/joy/"
               :author "Dr. Thomas Ager" :language "en-GB" :description "A little series about light."
               :hub "sunbeam" :repository "https://example.org/repository"}
     :pillars [{:id "light" :title "Light" :description "What does the sun give?"}]
     :posts   [(post 0 "sunbeam" "What is a \"sunbeam\" & why is 4 < 44? </script>" nil "moonbeam"
                     "<p>See <a href=\"/moonbeam/\">the moonbeam</a> &amp; <a href=\"https://example.org/sky\">the sky</a>, x[y[1]]&gt;2, and x]]>.</p>")
               (post 1 "moonbeam" "What is a moonbeam?" "sunbeam" "lantern" "<p>Light given back.</p>")
               (post 2 "lantern" "Who carries the lantern?" "moonbeam" nil "<p>Whoever walks first.</p>")]}))

(def ^:private credit "The voice is Candle, made up for a test, licence CC0.")

(defn- ffmpeg! [& words]
  (let [{:keys [exit err]} (common/run-command (concat ["ffmpeg" "-v" "error" "-y"] words))]
    (when-not (zero? exit) (throw (ex-info err {})))))

(defn- silent-mp3!
  "A silent narration in the public folder that is bound, and its entry."
  [slug seconds]
  (let [rel (common/public-rel :mp3 slug) file (common/public-path rel)]
    (fs/create-dirs (fs/parent file))
    (ffmpeg! "-f" "lavfi" "-i" "anullsrc=r=22050:cl=mono" "-t" seconds "-b:a" "32k" file)
    {:path rel :bytes (fs/size file) :seconds seconds}))

(defn- silent-video!
  "A silent grey video with its poster, and their entries."
  [slug seconds]
  (let [mp4 (common/public-rel :mp4 slug) poster (common/public-rel :poster slug)]
    (fs/create-dirs (fs/parent (common/public-path mp4)))
    (ffmpeg! "-f" "lavfi" "-i" "color=c=gray:s=1280x720:r=5" "-f" "lavfi" "-i" "anullsrc=r=22050:cl=mono" "-t" seconds
             "-c:v" "libx264" "-preset" "ultrafast" "-pix_fmt" "yuv420p" "-c:a" "aac" (common/public-path mp4))
    (ffmpeg! "-f" "lavfi" "-i" "color=c=gray:s=1280x720" "-frames:v" "1" (common/public-path poster))
    {:mp4    {:path mp4 :bytes (fs/size (common/public-path mp4)) :seconds seconds :width 1280 :height 720}
     :poster {:path poster}}))

(deftest a-little-guide-with-silent-media
  (binding [common/*build-dir*     (in-scratch "little" "build")
            common/*public-dir*    (in-scratch "little" "public")
            feeds/*published-file* (in-scratch "little" "published.edn")]
    (doseq [rel (cons "index.html" (map #(common/public-rel :page (:slug %)) (:posts little)))]
      (common/write-text! (common/public-path rel) "a stand-in for a page"))
    (let [site    (:site little)
          text    (fn [kind] (common/read-text (common/public-path (common/public-rel kind))))
          make!   (fn [media] (feeds/make! {:manifest little :media media :voice credit}))
          xmls    [:feed :podcast :sitemap]
          heard   {"sunbeam" {:mp3 (silent-mp3! "sunbeam" 4.4)} "moonbeam" {:mp3 (silent-mp3! "moonbeam" 2.2)}}
          filmed  (update heard "sunbeam" merge (silent-video! "sunbeam" 4.6))
          first-run (make! heard)]
      (testing "before any video exists"
        (is (= {:articles 3 :episodes 2 :places 4 :videos 0 :dates 3 :new-dates 3 :no-file [] :no-page []}
               (select-keys first-run [:articles :episodes :places :videos :dates :new-dates :no-file :no-page])))
        (is (= {:feed true :podcast true :sitemap true :cover true} (:wrote first-run)))
        (is (= 0 (times #"video:video|\.mp4|\.jpg</video" (text :sitemap))))
        (is (= ["sunbeam" "moonbeam" "lantern"]
               (map #(second (re-find #"/joy/([a-z]+)/$" (text-of % "link"))) (items (text :feed))))
            "one item for each post in reading order"))
      (testing "the article feed"
        (let [channel (child (parsed (text :feed)) "channel")
              item    (first (items (text :feed)))
              article (text-of item "content:encoded")]
          (is (= "https://example.org/joy/feed.xml" (get-in (child channel "atom:link") [:attrs :href])))
          (is (= "self" (get-in (child channel "atom:link") [:attrs :rel])))
          (is (= "What is a \"sunbeam\" & why is 4 < 44? </script>" (text-of item "title")) "a reader gets the title as it was written")
          (is (= "https://example.org/joy/sunbeam/" (text-of item "guid")))
          (is (= "The excerpt of sunbeam, with 4 < 44 & \"joy\"." (text-of item "description")))
          (is (= "Thu, 24 Dec 2026 18:00:00 GMT" (text-of item "pubDate")))
          (is (= "<p>See <a href=\"https://example.org/joy/moonbeam/\">the moonbeam</a> &amp; <a href=\"https://example.org/sky\">the sky</a>, x[y[1]]&gt;2, and x]]>.</p>" article)
              "the whole article, its links to posts full, its text whole even around the mark that ends CDATA, and the navigation left out")))
      (testing "the podcast feed"
        (let [channel (child (parsed (text :podcast)) "channel")
              [one two :as episodes] (items (text :podcast))]
          (is (= 2 (count episodes)) "a post without an MP3 is no episode")
          (is (= {"title" "Beat 6:50 | V1CT0R10U5" "itunes:author" "Dr. Thomas Ager" "language" "en-gb" "itunes:explicit" "false"
                  "description" (str "Beat 6:50 is a series of 3 posts on beating the 6:50 world record of the Scorned Wilderness raid in RuneScape Dragonwilds, to read, hear and watch. " credit)}
                 (into {} (for [tag ["title" "itunes:author" "language" "itunes:explicit" "description"]] [tag (text-of channel tag)]))))
          (is (= "Leisure" (get-in (child channel "itunes:category") [:attrs :text])))
          (is (= "Video Games" (get-in (child (child channel "itunes:category") "itunes:category") [:attrs :text])))
          (is (= "https://example.org/joy/cover.jpg" (get-in (child channel "itunes:image") [:attrs :href])))
          (is (= "https://example.org/joy/podcast.xml" (get-in (child channel "atom:link") [:attrs :href])))
          (is (= {:url "https://example.org/joy/audio/sunbeam.mp3" :type "audio/mpeg"
                  :length (str (fs/size (common/public-path "audio/sunbeam.mp3")))}
                 (:attrs (child one "enclosure"))))
          (is (= ["4" "2"] (map #(text-of % "itunes:duration") episodes)))
          (is (= ["1" "2"] (map #(text-of % "itunes:episode") episodes)))
          (is (= "https://example.org/joy/moonbeam/" (text-of two "guid")))
          (is (= "The excerpt of moonbeam, with 4 < 44 & \"joy\"." (text-of two "description")))
          (is (str/includes? (text-of two "content:encoded") credit) "the voice has its credit where the narration is offered")
          (is (not (re-find #"@|itunes:owner|itunes:email" (text :podcast))) "no email address")))
      (testing "a second run changes no byte of any file"
        (let [before (bytes-of-all common/*public-dir*)
              again  (make! heard)]
          (is (= {:feed false :podcast false :sitemap false :cover false} (:wrote again)))
          (is (= 0 (:new-dates again)))
          (is (= before (bytes-of-all common/*public-dir*)))))
      (testing "once a video and its poster exist the sitemap has them, and the feeds stay as they are"
        (let [run   (make! filmed)
              entry (child (second (places (text :sitemap))) "video:video")]
          (is (= {:feed false :podcast false :sitemap true :cover false} (:wrote run)))
          (is (= 1 (:videos run) (times #"<video:video>" (text :sitemap))))
          (is (= {"video:thumbnail_loc" "https://example.org/joy/video/sunbeam.jpg"
                  "video:title" "What is a \"sunbeam\" & why is 4 < 44? </script>"
                  "video:description" "The excerpt of sunbeam, with 4 < 44 & \"joy\"."
                  "video:content_loc" "https://example.org/joy/video/sunbeam.mp4"
                  "video:duration" "5"
                  "video:publication_date" "2026-12-24T18:00:00Z"}
                 (into {} (map (juxt :tag words)) (filter map? (:content entry)))))
          (doseq [kind xmls]
            (is (= [] (lost site (addresses-in-xml (text kind)))) (str "every address of " (name kind) " names a file")))))
      (testing "a video whose poster is still missing waits"
        (is (= 0 (:videos (make! (update filmed "sunbeam" dissoc :poster))))))
      (testing "an entry whose file is not there is left out and named"
        (let [run (make! (assoc filmed "lantern" {:mp3 {:path "audio/lantern.mp3" :bytes 1717 :seconds 44.0}}))]
          (is (= 2 (:episodes run)))
          (is (= ["audio/lantern.mp3"] (:no-file run)))
          (is (str/includes? (with-out-str (#'feeds/report run)) "so left out: audio/lantern.mp3"))))
      (testing "an MP3 with other bytes than media.edn has stops the run"
        (is (= (str "audio/sunbeam.mp3 has " (get-in heard ["sunbeam" :mp3 :bytes]) " bytes and publish/build/media.edn says 1717. Run bb guide:speech, which writes both.")
               (stopped #(make! (assoc-in heard ["sunbeam" :mp3 :bytes] 1717))))))
      (testing "the structured data of the pages, with and without media"
        (let [data (fn [media slug] (first (structured (pages/head (pages/page-of-post little media {:voice credit} (common/post-of little slug))))))
              all  (data filmed "sunbeam")]
          (is (= ["Article" "PodcastEpisode" "VideoObject"] (types all)))
          (is (= ["Article" "PodcastEpisode"] (types (data heard "sunbeam"))))
          (is (= ["Article"] (types (data heard "lantern"))))
          (is (= "What is a \"sunbeam\" & why is 4 < 44? </script>" (get (of-type all "Article") "headline"))
              "a title that would close the script is read back whole")
          (is (= "https://example.org/joy/video/sunbeam.jpg" (get (of-type all "Article") "image") (get (of-type all "VideoObject") "thumbnailUrl")))
          (is (= "https://example.org/joy/cover.jpg" (get (of-type (data heard "lantern") "Article") "image")) "without a poster the cover")
          (is (= "PT5S" (get (of-type all "VideoObject") "duration")))
          (is (= "PT4S" (get (of-type all "PodcastEpisode") "duration")))
          (is (= #{"2026-12-24T18:00:00Z"} (set [(get (of-type all "Article") "datePublished") (get (of-type all "PodcastEpisode") "datePublished")
                                                 (get (of-type all "VideoObject") "uploadDate")])))
          (is (= [] (lost site (addresses-in-json all))))))
      (testing "the links to the feeds are relative on the guide and full in a copy, and the structured data is the same in both"
        (let [head (fn [opts] (pages/head (pages/page-of-post little filmed (merge {:voice nil} opts) (first (:posts little)))))
              here (head {})
              copy (head {:media-base "https://example.org/joy/"})]
          (is (str/includes? here "<link rel=\"alternate\" type=\"application/rss+xml\" title=\"Beat 6:50, the articles\" href=\"../feed.xml\">"))
          (is (str/includes? here "<link rel=\"alternate\" type=\"application/rss+xml\" title=\"Beat 6:50, the podcast\" href=\"../podcast.xml\">"))
          (is (str/includes? copy "href=\"https://example.org/joy/feed.xml\">"))
          (is (str/includes? copy "href=\"https://example.org/joy/podcast.xml\">"))
          (is (= (structured here) (structured copy)))
          (is (= 0 (times #"\{\{|\}\}" here)) "no two braces side by side, which a check reads as a placeholder"))))))

;; ---------------------------------------------------------------------------------------
;; Lengths and dates

(deftest lengths-and-dates-as-feeds-write-them
  (is (= ["PT44S" "PT18M31S" "PT22M" "PT1H2M11S" "PT1H" "PT1S"] (map feeds/iso-duration [44 1111.4 1320 3730.7 3600 0.2])))
  (is (= [1111 1112 1] (map feeds/whole-seconds [1111.4 1111.5 0.0])))
  (is (= "Thu, 24 Dec 2026 18:22:00 GMT" (feeds/rss-date "2026-12-24T18:22:00Z"))))

(deftest a-date-is-given-once-and-never-changed
  (let [now   (Instant/parse "2027-04-04T11:11:11.5Z")
        first-dates (feeds/with-dates {} ["sunbeam" "moonbeam"] now)]
    (is (= {"sunbeam" "2026-12-24T18:00:00Z" "moonbeam" "2026-12-24T18:01:00Z"} first-dates) "one minute apart, whatever the clock says")
    (is (= first-dates (feeds/with-dates first-dates ["moonbeam" "sunbeam"] now)) "another order changes nothing")
    (is (= (assoc first-dates "lantern" "2027-04-04T11:11:11Z" "comet" "2027-04-04T11:12:11Z")
           (feeds/with-dates first-dates ["lantern" "sunbeam" "comet" "moonbeam"] now)) "a later post takes the moment it is first seen")
    (is (= "2026-12-24T18:02:00Z" (get (feeds/with-dates first-dates ["lantern"] (Instant/parse "2026-12-24T17:17:00Z")) "lantern"))
        "and never one before a date already given")
    (binding [feeds/*published-file* (in-scratch "dates" "published.edn")]
      (is (= first-dates (feeds/give-dates! ["sunbeam" "moonbeam"]) (feeds/published)))
      (let [before (common/read-text feeds/*published-file*)]
        (is (= first-dates (feeds/give-dates! ["moonbeam"])) "a post that is gone keeps its date")
        (is (= before (common/read-text feeds/*published-file*)))))))

(deftest the-reader-of-xml-refuses-a-broken-file
  (is (= "joy" (words (parsed "<a>joy</a>"))))
  (doseq [broken ["<a>joy" "<a>4 < 44</a>" "<a>sun & moon</a>" "<a><b></a></b>"]]
    (is (thrown? Exception (parsed broken)) broken)))

;; ---------------------------------------------------------------------------------------
;; The 34 posts and v1ct0r10u5 as they lie on disk

(defn- check-podcast
  "Judges every episode of a podcast feed against its file on disk and against media.edn.
  Returns the number of episodes."
  [text]
  (let [by-slug (into {} (map (juxt :slug identity)) (:posts @series))
        site    (:site @series)
        told    (for [item (items text)
                      :let [slug (second (re-find #"/([^/]+)/$" (text-of item "guid")))
                            post (by-slug slug)
                            {:keys [url length type]} (:attrs (child item "enclosure"))
                            file (file-of site url)]]
                  {:slug     slug
                   :length   [(parse-long length) (when file (fs/size file))]
                   :seconds  [(parse-long (text-of item "itunes:duration")) (Math/round (double (get-in @media [slug :mp3 :seconds])))]
                   :number   [(parse-long (text-of item "itunes:episode")) (inc (:n post))]
                   :guid     [(text-of item "guid") (common/page-address site slug)]
                   :date     [(text-of item "pubDate") (feeds/rss-date (get @published-now slug))]
                   :excerpt  [(text-of item "description") (:excerpt post)]
                   :type     [type "audio/mpeg"]})]
    (is (= (filter #(get-in @media [% :mp3]) (map :slug (:posts @series))) (map :slug told)) "every post with an MP3, in reading order")
    (doseq [what [:length :seconds :number :guid :date :excerpt :type]]
      (is (= [] (remove (fn [t] (apply = (what t))) told)) (str "the " (name what) " of every episode")))
    (count told)))

(deftest the-files-on-disk
  (let [site   (:site @series)
        slugs  (map :slug (:posts @series))
        text   (fn [kind] (common/read-text (common/public-path (common/public-rel kind))))]
    (is (= (set slugs) (set (keys @published-now))) "publish/published.edn has one date for each slug")
    (is (= (for [i (range 34)] (str (.plusSeconds (Instant/parse "2026-12-24T18:00:00Z") (* 60 i)))) (map @published-now slugs))
        "one minute apart in reading order")
    (if-not (every? text [:feed :podcast :sitemap])
      (is false "feed.xml, podcast.xml and sitemap.xml are written by bb guide:feeds")
      (let [listed   (places (text :sitemap))
            videos   (keep #(child % "video:video") listed)
            named    (mapcat (comp addresses-in-xml text) [:feed :podcast :sitemap])]
        (is (= 34 (count (items (text :feed)))))
        (is (= (map #(common/page-address site %) slugs) (map #(text-of % "link") (items (text :feed)))))
        (is (= (cons (:base-url site) (map #(common/page-address site %) slugs)) (map #(text-of % "loc") listed)))
        (is (= [] (lost site named)) "every address begins with the base address and names a file")
        (doseq [video videos
                :let [slug (second (re-find #"/video/(.+)\.mp4$" (text-of video "video:content_loc")))]]
          (is (= (parse-long (text-of video "video:duration")) (Math/round (double (get-in @media [slug :mp4 :seconds])))) slug))
        (println (str "on disk: feed.xml " (count (items (text :feed))) " items, podcast.xml " (check-podcast (text :podcast))
                      " episodes, sitemap.xml " (count listed) " entries with " (count videos) " videos, media.edn names "
                      (count (keep :mp4 (vals @media))) " videos, addresses " (count named) ", naming no file " (count (lost site named))))))))

(deftest the-34-posts-made-twice
  (binding [common/*build-dir* (in-scratch "whole" "build")]
    (let [out    (in-scratch "whole" "out")
          site   (:site @series)
          opts   {:manifest @series :media @media :out out}
          run    (feeds/make! opts)
          before (bytes-of-all out)
          again  (feeds/make! opts)
          text   (fn [kind] (common/read-text (fs/path out (common/public-rel kind))))
          shown  (filter #(and (get-in @media [% :mp4]) (get-in @media [% :poster])) (map :slug (:posts @series)))
          videos (keep #(child % "video:video") (places (text :sitemap)))
          cover  (str (fs/path out "cover.jpg"))]
      (is (= [34 35 0] ((juxt :articles :places :new-dates) run)))
      (is (= (:episodes run) (check-podcast (text :podcast))))
      (is (= (count shown) (:videos run) (count videos)))
      (is (= (for [slug shown] (Math/round (double (get-in @media [slug :mp4 :seconds])))) (map #(parse-long (text-of % "video:duration")) videos)))
      (doseq [kind [:feed :podcast :sitemap]]
        (is (= [] (lost site (addresses-in-xml (text kind)))) (name kind)))
      (testing "the article of every item is the article of its page with full links"
        (doseq [[item post] (map vector (items (text :feed)) (:posts @series))
                :let [article (text-of item "content:encoded")]]
          (is (= (pages/article-html post #(common/page-address site %) (set (map :slug (:posts @series)))) article) (:slug post))
          (is (= [] (lost site (filter #(str/starts-with? % (:base-url site)) (map second (re-seq #"href=\"([^\"]*)\"" article))))))
          (is (= 0 (times #"href=\"(?!https?://)|\{\{" article)) "no relative address and no placeholder")))
      (testing "a second run changes no byte"
        (is (= #{false} (set (vals (:wrote again)))))
        (is (= before (bytes-of-all out))))
      (testing "the cover"
        (is (= [3000 3000] (feeds/image-size cover) (feeds/image-size (common/public-path "cover.jpg"))))
        (is (< (fs/size cover) 512000))
        (is (< (fs/size (common/public-path "cover.jpg")) 512000)))
      (testing "nothing private"
        (is (not-any? #(re-find #"[\w.]+@[\w-]+\.\w|[CD]:\\|sangha-vault|itunes:email" (text %)) [:feed :podcast :sitemap])))
      (println (str "made twice: items " (:articles run) ", episodes " (:episodes run) ", entries " (:places run) ", videos " (:videos run)
                    ", cover " (fs/size cover) " bytes, files changed by the second run " (count (filter val (:wrote again))))))))

(defn- check-page
  "Judges the structured data of one page against media and the dates. Returns the number of
  each type it has."
  [site media {:keys [slug html real-files]}]
  (let [scripts (structured html)
        data    (first scripts)
        entry   (get media slug)]
    (is (= 1 (count scripts)) (str slug " carries one JSON-LD"))
    (is (= vocabulary (get data "@context")))
    (is (= (if slug
             (remove nil? ["Article" (when (:mp3 entry) "PodcastEpisode") (when (:mp4 entry) "VideoObject")])
             ["WebSite" "PodcastSeries"])
           (types data)) (str slug))
    (is (every? #(str/starts-with? % (:base-url site)) (addresses-in-json data)) (str slug))
    (when real-files
      (is (= [] (lost site (addresses-in-json data))) (str slug)))
    (when slug
      (is (= #{(get @published-now slug)} (set (keep identity (mapcat (fn [thing] [(get thing "datePublished") (get thing "uploadDate")]) (get data "@graph"))))) slug)
      (doseq [[kind type-name] [[:mp3 "PodcastEpisode"] [:mp4 "VideoObject"]]
              :when (kind entry)]
        (is (= (Math/round (double (get-in entry [kind :seconds]))) (seconds-of (get (of-type data type-name) "duration"))) (str slug " " type-name))))
    (frequencies (types data))))

(deftest the-structured-data-of-every-page
  (let [site   (:site @series)
        judge  (fn [media real-files]
                 (apply merge-with + (for [post (cons nil (:posts @series))]
                                       (check-page site media
                                                   {:slug (:slug post) :real-files real-files
                                                    :html (pages/head (if post
                                                                        (pages/page-of-post @series media {:voice nil} post)
                                                                        (pages/page-of-index @series media {:voice nil})))}))))
        filmed (into {} (for [{:keys [slug n]} (:posts @series)]
                          [slug {:mp3    {:path (common/public-rel :mp3 slug) :bytes 1717 :seconds (+ 1111.4 n)}
                                 :mp4    {:path (common/public-rel :mp4 slug) :bytes 4444 :seconds (+ 1111.6 n) :width 1280 :height 720}
                                 :poster {:path (common/public-rel :poster slug)}}]))
        now    (judge @media true)
        none   (judge {} true)
        whole  (judge filmed false)
        posts  {"WebSite" 1 "PodcastSeries" 1 "Article" 34}]
    (is (= posts none) "before any media")
    (is (= (assoc posts "PodcastEpisode" 34 "VideoObject" 34) whole) "with every media")
    (println (str "structured data of 35 pages with the media there is now: " (pr-str (into (sorted-map) now)))))
  (testing "the pages on disk"
    (let [htmls   (for [slug (cons nil (map :slug (:posts @series)))]
                    (common/read-text (common/public-path (if slug (common/public-rel :page slug) "index.html"))))
          carried (map (comp count structured) htmls)]
      (println (str "pages on disk " (count (remove nil? htmls)) ", each JSON-LD in them read as valid JSON, carrying it "
                    (count (filter pos? carried)) (when (some zero? carried) ". Run bb guide:pages to write the others again"))))))

(deftest no-visible-words-of-the-feeds-break-the-style
  (let [said [(feeds/series-line (:site @series) 34) (second (re-find #"class=\"line\">([^<]+)<" (feeds/cover-card (:site @series) 34)))]]
    (doseq [sentence said]
      (is (not (re-find #"[;—]|:(?!\d)" sentence)) sentence))))
