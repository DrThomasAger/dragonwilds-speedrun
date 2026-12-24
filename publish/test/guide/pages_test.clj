(ns guide.pages-test
  "Tests of the Article Pages.

  Three kinds of test are here. The first kind builds pages of a little series of three
  posts, made up for these tests, and reads their HTML. The second kind builds the 34 posts
  into a folder of its own inside the scratch folder, with media made up for every post, so
  the players and the transcript are tested before any audio exists. The third kind reads
  v1ct0r10u5 as it lies on disk: the 35 pages, their one h1, their links, and their width
  in a window of 412 pixels, measured by the browser.

  Tests that write use a folder of their own inside the scratch folder and take it away
  again."
  (:require [babashka.fs :as fs]
            [cheshire.core :as json]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [guide.common :as common]
            [guide.manifest :as manifest]
            [guide.pages :as pages]))

;; ---------------------------------------------------------------------------------------
;; What the tests share

(def ^:private scratch
  (delay (let [parent (common/scratch-dir)]
           (fs/create-dirs parent)
           (str (fs/create-temp-dir {:dir parent :prefix "pages-test-"})))))

(use-fixtures :once
  (fn [tests]
    (tests)
    (when (realized? scratch)
      (fs/delete-tree @scratch))))

(def ^:private captions-of-this-machine
  "What guide.captions gives for the transcript where the tests run, or nothing while that
  stage is not written."
  pages/*from-captions*)

(use-fixtures :each
  (fn [test]
    ;; Every test groups the transcript from the script and the timing, so it reads the same
    ;; before and after guide.captions is written. The tests of that function bind their own.
    (binding [pages/*from-captions* (delay nil)]
      (test))))

(def ^:private bb
  "The Babashka that runs these tests, for the tests that start another."
  (.orElse (.command (.info (java.lang.ProcessHandle/current))) "bb"))

(defn- in-scratch [& parts]
  (str (apply fs/path @scratch parts)))

(def ^:private series
  "The manifest of the 34 posts, read afresh once for all the tests."
  (delay (manifest/build)))

(defn- blocks-of [markdown]
  (manifest/read-blocks "joy/22-sunbeam.md"
                        (map-indexed (fn [i line] [(inc i) line]) (str/split markdown #"\n" -1))))

(def ^:private little
  "A series of three posts in two pillars, made up for these tests. The first post has every
  kind of block, a link to another post, a full address, a placeholder and the navigation."
  (delay
    (let [post (fn [n slug title pillar prev next markdown]
                 {:n n :slug slug :title title :pillar pillar :series-order n :prev prev :next next
                  :excerpt          (str "The excerpt of " slug ", with 4 < 44 & \"joy\".")
                  :tags             ["#beat-650" pillar]
                  :meta-title       (str "Meta title of " slug)
                  :meta-description (str "Meta description of " slug " & more.")
                  :source           (str "content/blog/posts/0" n "-" slug ".md")
                  :words            22
                  :blocks           (blocks-of markdown)})]
      {:site    {:name "V1CT0R10U5" :series "Beat 6:50" :base-url "https://example.org/joy/"
                 :author "Dr. Thomas Ager" :language "en-GB"
                 :description "A little series about light, made for a test & read by nobody."
                 :hub "sunbeam" :repository "https://example.org/repository"}
       :pillars [{:id "light" :title "Light & Warmth" :description "What does the sun give? Light & warmth."}
                 {:id "night" :title "Night" :description "What does the moon give?"}]
       :posts   [(post 0 "sunbeam" "What is a \"sunbeam\" & why is 4 < 44?" "light" nil "moonbeam"
                       (str/join "\n"
                                 ["***The sunbeam*** is **22 rays** of light & warmth, and 4 < 44."
                                  ""
                                  "## How bright is it?"
                                  ""
                                  "| Ray | Colour | Warmth | Reach | Finder |"
                                  "|---|---|---|---|---|"
                                  "| 1 | **gold** | 44 | 1111 | ***Lantern*** |"
                                  "| 2 | amber | 22 | 1717 | [Moonbeam](/moonbeam/) |"
                                  ""
                                  "- Read **[What is a moonbeam?](/moonbeam/)** next."
                                  "- Press `Q` and watch [the sky](https://example.org/sky?t=44&joy=1)."
                                  ""
                                  "1. Open the window."
                                  "2. Look up."
                                  ""
                                  "> \"The sun is up.\" ([the sky](https://example.org/sky?t=22))"
                                  ""
                                  "{{update when the sun has risen 1717 times}}"
                                  ""
                                  "<!-- series-nav -->"
                                  "**Next →** [What is a moonbeam?](/moonbeam/)"
                                  ""
                                  "**Series index:** [What is a sunbeam?](/sunbeam/)"
                                  "<!-- /series-nav -->"]))
                 (post 1 "moonbeam" "What is a moonbeam?" "light" "sunbeam" "lantern"
                       "***The moonbeam*** is the light of the sun, **given back**.")
                 (post 2 "lantern" "Who carries the lantern?" "night" "moonbeam" nil
                       "***The lantern*** is carried by whoever walks first.")]})))

(def ^:private voice "Voice: Candle, a voice made up for a test. Licence CC0.")

(defn- all-media
  "media.edn as it is once every post of a manifest is spoken and filmed, with made-up sizes."
  [manifest]
  (into {} (for [{:keys [slug n]} (:posts manifest)]
             [slug {:mp3    {:path (common/public-rel :mp3 slug) :bytes 3040870 :seconds (+ 1111.0 n)}
                    :mp4    {:path (common/public-rel :mp4 slug) :bytes 4404404 :seconds (+ 1111.0 n) :width 1280 :height 720}
                    :vtt    {:path (common/public-rel :vtt slug)}
                    :poster {:path (common/public-rel :poster slug)}}])))

(defn- post-html
  "The text of the page of one post of a manifest."
  ([manifest media slug] (post-html manifest media slug {}))
  ([manifest media slug opts]
   (pages/page-text (pages/page-of-post manifest media (merge {:voice nil} opts) (common/post-of manifest slug)))))

(defn- index-html
  ([manifest media] (index-html manifest media {}))
  ([manifest media opts]
   (pages/page-text (pages/page-of-index manifest media (merge {:voice nil} opts)))))

(defn- times [pattern text] (count (re-seq pattern text)))

(defn- in-order?
  "True when every piece is in the text and each stands after the one before it."
  [text pieces]
  (loop [from 0, pieces pieces]
    (if-let [piece (first pieces)]
      (if-let [at (str/index-of text piece from)]
        (recur (+ at (count piece)) (rest pieces))
        false)
      true)))

(defn- spaced
  "HTML stripped of its tags, with every run of white space made one space."
  [html]
  (str/trim (str/replace (common/html->text html) #"\s+" " ")))

(defn- between
  "The part of a text from the first of open to the first of close after it, both included."
  [text open close]
  (when-let [from (str/index-of text open)]
    (when-let [to (str/index-of text close from)]
      (subs text from (+ to (count close))))))

(defn- addresses
  "Every address a page names in href, src or poster, with the tag that names it."
  [html]
  (for [[_ tag attributes] (re-seq #"<([a-z0-9]+)(\s[^>]*)?>" html)
        [_ attribute value] (re-seq #"\s(href|src|poster)=\"([^\"]*)\"" (str attributes))]
    {:tag tag :attribute attribute :value (common/html->text value)
     :rel (second (re-find #"\srel=\"([^\"]*)\"" (str attributes)))}))

(defn- full? [address] (boolean (re-find #"^[a-z][a-z0-9+.-]*:" address)))

(defn- body-of
  "The part of a page a reader is shown, from <body> to </body>. The head has tests of its
  own, since the stage that writes feeds adds its links and its structured data there."
  [html]
  (between html "<body>" "</body>"))

(defn- scripts-that-run
  "The number of scripts a page runs. Structured data in a script of type
  application/ld+json is read by a search engine and runs nothing."
  [html]
  (times #"<script(?![^>]*type=\"application/ld\+json\")" html))

(defn- loads?
  "True for an address a browser fetches when it opens the page: a source, a poster, and a
  link other than those that only name a page, such as the canonical one and a feed."
  [{:keys [tag attribute rel]}]
  (or (contains? #{"src" "poster"} attribute)
      (and (= "link" tag) (not (contains? #{"canonical" "alternate" "prev" "next"} rel)))))

(defn- from-another-site
  "The addresses of a page that a browser would fetch from another site."
  [html]
  (filter #(and (loads? %) (full? (:value %)) (not= "data:," (:value %))) (addresses html)))

(def ^:private never-closed #{"meta" "link" "track" "br" "hr" "img" "input" "source" "wbr" "col"})

(defn- unbalanced
  "The first tag of a page that is closed out of its turn or is never closed, or nil when
  every element that is opened is closed in its turn."
  [html]
  (loop [tags  (re-seq #"<(/?)([a-z][a-z0-9]*)(?:\s[^>]*)?>" (str/replace html #"(?s)(<script[^>]*>).*?(</script>)" "$1$2"))
         open  ()]
    (if-let [[tag closing tag-name] (first tags)]
      (cond
        (contains? never-closed tag-name) (recur (rest tags) open)
        (= "" closing)                    (recur (rest tags) (conj open tag-name))
        (= tag-name (first open))         (recur (rest tags) (rest open))
        :else                             tag)
      (when (seq open) (str "<" (first open) ">")))))

(defn- write-script!
  "A script and its timing in the working folder that is bound: an opening and two blocks,
  four utterances in all."
  [slug]
  (common/write-edn! (common/script-file slug)
                     {:slug slug
                      :utterances [{:id "u001" :block nil :kind :opening :show "The opening words of a test." :say "the opening words of a test"}
                                   {:id "u002" :block "b001" :kind :heading :show "A heading & its <mark>" :say "a heading and its mark"}
                                   {:id "u003" :block "b002" :kind :paragraph :show "The first sentence." :say "the first sentence"}
                                   {:id "u004" :block "b002" :kind :paragraph :show "The second sentence." :say "the second sentence"}]})
  (common/write-edn! (common/timing-file slug)
                     {:slug slug :voice "candle" :duration 1111.0
                      :utterances [{:id "u001" :start 0.0 :end 4.0}
                                   {:id "u002" :start 4.4 :end 6.0}
                                   {:id "u003" :start 22.25 :end 30.0}
                                   {:id "u004" :start 1717.0 :end 1720.0}]}))

;; ---------------------------------------------------------------------------------------
;; Words and numbers

(deftest lengths-and-sizes-are-said-in-words
  (is (= "44 seconds" (pages/length-of 44)))
  (is (= "1 minute" (pages/length-of 60.2)))
  (is (= "12 minutes 14 seconds" (pages/length-of 734.2)))
  (is (= "18 minutes 31 seconds" (pages/length-of 1111)))
  (is (= "1 hour 2 minutes 2 seconds" (pages/length-of 3722)))
  (is (= "0 seconds" (pages/length-of 0.2)))
  (is (= "1 minute" (pages/minutes-of 22)) "a narration is never said to be 0 minutes long")
  (is (= "29 minutes" (pages/minutes-of 1717)))
  (is (= "3 hours 31 minutes" (pages/hours-and-minutes 12660)))
  (is (= "44 minutes" (pages/hours-and-minutes 2640)))
  (is (= "2 hours" (pages/hours-and-minutes 7200)))
  (is (= "0:00" (pages/clock 0)))
  (is (= "0:07" (pages/clock 7.9)) "a moment is named by the second it lies in")
  (is (= "18:31" (pages/clock 1111)))
  (is (= "1:02:11" (pages/clock 3731)))
  (is (= "2.9 MB" (pages/megabytes 3040870)))
  (is (= "0.0 MB" (pages/megabytes 1717)))
  (is (= "14.3 MB" (pages/megabytes 15000000))))

;; ---------------------------------------------------------------------------------------
;; The brand and the voice

(deftest the-theme-colour-is-the-paper-of-the-brand
  (let [theme (pages/theme-colours)
        brand (common/read-edn common/brand-edn)
        css   (common/read-text common/brand-css)]
    (is (= (get-in brand [:colours :paper :hex]) (:light theme)) "the light theme colour is the paper of brand.edn")
    (is (str/includes? (between css ":root[data-theme=\"dark\"]" "}") (str "--paper:" (:dark theme)))
        "the dark theme colour is the paper of the dark scheme of brand.css")
    (is (not= (:light theme) (:dark theme)))))

(deftest the-credit-line-of-the-voice-is-read-from-its-file
  (let [file (in-scratch "voice" "voice.edn")]
    (with-redefs [common/voice-file file]
      (is (nil? (pages/voice-credit)) "no voice file, no credit line")
      (common/write-edn! file {:voice "candle" :credit-line (str "  " voice " ") :credit "another"})
      (is (= voice (pages/voice-credit)) ":credit-line comes first")
      (common/write-edn! file {:voice "candle" :credit voice})
      (is (= voice (pages/voice-credit)))
      (common/write-edn! file {:voice {:name "candle" :the-credit-shown voice}})
      (is (= voice (pages/voice-credit)) "a key with credit in its name is found where it lies")
      (common/write-edn! file {:voice "candle" :licence "CC0"})
      (is (= "publish/voice.edn has no credit line. The pages read :credit-line, the sentence the site shows under each narration."
             (try (pages/voice-credit) (catch clojure.lang.ExceptionInfo e (when (:stop (ex-data e)) (ex-message e)))))
          "a voice without a credit line stops the run"))))

;; ---------------------------------------------------------------------------------------
;; The head

(deftest the-head-of-a-posts-page
  (let [page (pages/page-of-post @little (all-media @little) {:voice nil} (common/post-of @little "sunbeam"))
        head (pages/head page)]
    (is (in-order? head ["<!doctype html>"
                         "<html lang=\"en-GB\">"
                         "<head>"
                         "<meta charset=\"utf-8\">"
                         "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                         "<title>Meta title of sunbeam | V1CT0R10U5</title>"
                         "<meta name=\"description\" content=\"Meta description of sunbeam &amp; more.\">"
                         "<link rel=\"canonical\" href=\"https://example.org/joy/sunbeam/\">"
                         "<meta property=\"og:type\" content=\"article\">"
                         "<meta property=\"og:locale\" content=\"en_GB\">"
                         "<meta property=\"og:title\" content=\"What is a &quot;sunbeam&quot; &amp; why is 4 &lt; 44?\">"
                         "<meta property=\"og:description\" content=\"Meta description of sunbeam &amp; more.\">"
                         "<meta property=\"og:url\" content=\"https://example.org/joy/sunbeam/\">"
                         "<meta property=\"og:image\" content=\"https://example.org/joy/video/sunbeam.jpg\">"
                         "<meta name=\"twitter:card\" content=\"summary_large_image\">"
                         "<meta name=\"twitter:title\" content=\"What is a &quot;sunbeam&quot; &amp; why is 4 &lt; 44?\">"
                         "<meta name=\"twitter:description\" content=\"Meta description of sunbeam &amp; more.\">"
                         "<meta name=\"twitter:image\" content=\"https://example.org/joy/video/sunbeam.jpg\">"
                         "<link rel=\"stylesheet\" href=\"../brand.css\">"
                         "<link rel=\"stylesheet\" href=\"../guide.css\">"
                         "</head>"]))
    (is (str/ends-with? head "</head>\n"))
    (is (str/includes? head (str "<meta name=\"theme-color\" media=\"(prefers-color-scheme: light)\" content=\""
                                 (:light (pages/theme-colours)) "\">")))
    (is (str/includes? head (str "<meta name=\"theme-color\" media=\"(prefers-color-scheme: dark)\" content=\""
                                 (:dark (pages/theme-colours)) "\">")))
    (is (str/includes? head "<meta name=\"author\" content=\"Dr. Thomas Ager\">"))
    (is (str/includes? head "<link rel=\"icon\" href=\"data:,\">") "a browser is told there is no picture for its tab, so it asks for none")
    (is (= 2 (times #"<link rel=\"stylesheet\"" head)))
    (is (= 0 (scripts-that-run head)))
    (testing "the whole page starts with exactly this head"
      (is (str/starts-with? (pages/page-text page) head)))
    (testing "without a poster the head names no picture"
      (let [bare (pages/head (pages/page-of-post @little {} {:voice nil} (common/post-of @little "sunbeam")))]
        (is (not (str/includes? bare "og:image")))
        (is (not (str/includes? bare "twitter:image")))
        (is (str/includes? bare "<meta name=\"twitter:card\" content=\"summary\">"))))))

(deftest the-head-of-the-index
  (binding [common/*public-dir* (in-scratch "head-of-the-index")]
    (let [page (pages/page-of-index @little {} {:voice nil})
          head (pages/head page)]
      (is (in-order? head ["<html lang=\"en-GB\">"
                           "<title>Beat 6:50, the Dragonwilds raid speedrunning guide | V1CT0R10U5</title>"
                           "<meta name=\"description\" content=\"A little series about light, made for a test &amp; read by nobody.\">"
                           "<link rel=\"canonical\" href=\"https://example.org/joy/\">"
                           "<meta property=\"og:type\" content=\"website\">"
                           "<meta property=\"og:site_name\" content=\"V1CT0R10U5\">"
                           "<meta property=\"og:title\" content=\"Beat 6:50, the Dragonwilds raid speedrunning guide\">"
                           "<meta property=\"og:url\" content=\"https://example.org/joy/\">"
                           "<meta name=\"twitter:card\" content=\"summary\">"
                           "<link rel=\"stylesheet\" href=\"brand.css\">"
                           "<link rel=\"stylesheet\" href=\"guide.css\">"]))
      (is (not (str/includes? head "og:image")) "no cover is in the public folder yet")
      (testing "once the cover lies in the public folder, the index names it in full"
        (common/write-text! (common/public-path (common/public-rel :cover)) "a stand-in for a picture")
        (let [with-cover (pages/head (pages/page-of-index @little {} {:voice nil}))]
          (is (str/includes? with-cover "<meta property=\"og:image\" content=\"https://example.org/joy/cover.jpg\">"))
          (is (str/includes? with-cover "<meta name=\"twitter:image\" content=\"https://example.org/joy/cover.jpg\">")))))))

;; ---------------------------------------------------------------------------------------
;; A post's page

(deftest a-posts-page-has-its-pieces-in-their-order
  (let [html (post-html @little {} "moonbeam" {:voice voice})]
    (is (in-order? html ["</head>"
                         "<body>"
                         "<a class=\"skip\" href=\"#article\">Skip to the article</a>"
                         "<header class=\"page-header\">"
                         "<a href=\"../index.html\">Back to the index of Beat 6:50</a>"
                         "<h1 id=\"title\">What is a moonbeam?</h1>"
                         "<p class=\"lede\">The excerpt of moonbeam, with 4 &lt; 44 &amp; \"joy\".</p>"
                         "<a href=\"../index.html#pillar-light\">Light &amp; Warmth</a>, post 2 of 3</p>"
                         "</header>"
                         "<main>"
                         "<article id=\"article\" aria-labelledby=\"title\">"
                         "<p><strong><em>The moonbeam</em></strong> is the light of the sun, <strong>given back</strong>.</p>"
                         "</article>"
                         "<nav class=\"neighbours\" aria-label=\"Previous and next post\">"
                         "<a class=\"previous\" rel=\"prev\" href=\"../sunbeam/index.html\">Previous post, What is a \"sunbeam\" &amp; why is 4 &lt; 44?</a>"
                         "<a class=\"next\" rel=\"next\" href=\"../lantern/index.html\">Next post, Who carries the lantern?</a>"
                         "</nav>"
                         "</main>"
                         "<footer>"
                         "<p>Written by Dr. Thomas Ager.</p>"
                         (str "<p>" voice "</p>")
                         "<a href=\"https://example.org/repository/blob/main/content/blog/posts/01-moonbeam.md\">The source of this post on GitHub</a>"
                         "<a href=\"../index.html\">Back to the index</a>"
                         "</footer>"
                         "</body>"
                         "</html>"]))
    (is (str/ends-with? html "</html>\n"))
    (is (= 1 (times #"<h1[\s>]" html)) "the title is the one h1")
    (is (= 0 (times #"<(audio|video|track|details)[\s>]" html)) "before any media exists a page has the article alone")
    (is (= 0 (scripts-that-run html)) "and runs no script")
    (is (nil? (unbalanced html)) "every element that is opened is closed in its turn"))
  (testing "the first post has no previous post and the last no next"
    (let [first-page (post-html @little {} "sunbeam")
          last-page  (post-html @little {} "lantern")]
      (is (= 0 (times #"rel=\"prev\"" first-page)))
      (is (= 1 (times #"rel=\"next\" href=\"\.\./moonbeam/index\.html\"" first-page)))
      (is (= 1 (times #"rel=\"prev\" href=\"\.\./moonbeam/index\.html\"" last-page)))
      (is (= 0 (times #"rel=\"next\"" last-page)))
      (is (str/includes? last-page "<a href=\"../index.html#pillar-night\">Night</a>, post 3 of 3</p>"))))
  (testing "no voice, no line for it"
    (is (not (str/includes? (post-html @little {} "moonbeam") "Voice:")))))

(deftest the-article-is-the-blocks-with-their-links-made-relative
  (let [html    (post-html @little {} "sunbeam")
        article (between html "<article" "</article>")]
    (is (str/includes? article "<p><strong><em>The sunbeam</em></strong> is <strong>22 rays</strong> of light &amp; warmth, and 4 &lt; 44.</p>")
        "a block is written as the manifest has it")
    (is (str/includes? article "<h2 id=\"b002\">How bright is it?</h2>") "a heading takes the id of its block")
    (is (in-order? article ["<div class=\"table-box columns-5\" role=\"group\" aria-label=\"Table: Ray, Colour, Warmth, Reach, Finder\" tabindex=\"0\">"
                            "<table>" "<th>Ray</th>" "<td><strong>gold</strong></td>" "</table>" "</div>"])
        "a table lies in a box of its own that the keyboard reaches and a screen reader names")
    (is (str/includes? article "<td><a href=\"../moonbeam/index.html\">Moonbeam</a></td>") "a link to a post is the way to its page")
    (is (str/includes? article "<li>Read <strong><a href=\"../moonbeam/index.html\">What is a moonbeam?</a></strong> next.</li>"))
    (is (str/includes? article "<a href=\"https://example.org/sky?t=44&amp;joy=1\">the sky</a>") "a full address stays exactly as it was written")
    (is (str/includes? article "<li>Press <code>Q</code> and watch"))
    (is (in-order? article ["<ol>" "<li>Open the window.</li>" "<li>Look up.</li>" "</ol>"]))
    (is (in-order? article ["<blockquote>" "<p>\"The sun is up.\" (<a href=\"https://example.org/sky?t=22\">the sky</a>)</p>" "</blockquote>"]))
    (is (not (re-find #"\{\{|\}\}" (body-of html))) "the placeholder stays out")
    (is (not (str/includes? html "1717 times")))
    (is (not (str/includes? article "Series index")) "the navigation written for Ghost stays out")
    (is (not (re-find #"href=\"/" html)) "no address starts at the root of a site"))
  (testing "a feed takes the same article with full addresses"
    (let [post  (common/post-of @little "sunbeam")
          slugs (set (map :slug (:posts @little)))
          feed  (pages/article-html post #(common/page-address (:site @little) %) slugs)]
      (is (str/includes? feed "<td><a href=\"https://example.org/joy/moonbeam/\">Moonbeam</a></td>"))
      (is (not (str/includes? feed "{{")))))
  (testing "a link to a post the series does not have stops the run"
    (let [post (assoc (common/post-of @little "moonbeam") :blocks (blocks-of "See [the comet](/comet/)."))]
      (is (= "content/blog/posts/01-moonbeam.md block b001: a link to /comet/, which is no post of the manifest."
             (try (pages/article-html post identity #{"sunbeam" "moonbeam"})
                  (catch clojure.lang.ExceptionInfo e (when (:stop (ex-data e)) (ex-message e)))))))))

(deftest no-word-of-any-post-changes-on-its-page
  (let [slugs (set (map :slug (:posts @series)))
        told  (for [post (:posts @series)
                    :let [article (between (post-html @series (all-media @series) (:slug post)) "<article" "</article>")
                          shown   (remove #(or (:nav %) (:waiting %)) (:blocks post))
                          here    (spaced article)
                          there   (spaced (str/join "\n" (map :html shown)))]]
                {:slug      (:slug post)
                 :same      (= here there)
                 :blocks    (count shown)
                 :links     (times #"<a href=" article)
                 :post-links (times #"<a href=\"\.\./[a-z0-9-]+/index\.html\">" article)
                 :expected-links (reduce + (map #(times #"<a href=" (:html %)) shown))
                 :expected-post-links (reduce + (map #(times #"<a href=\"/" (:html %)) shown))
                 :tables    (times #"<div class=\"table-box columns-\d\" role=\"group\" aria-label=\"Table: [^\"]+\" tabindex=\"0\">" article)
                 :expected-tables (count (filter #(= :table (:kind %)) shown))
                 :headings  (times #"<h2 id=\"b\d\d\d\">" article)
                 :expected-headings (count (filter #(= :heading (:kind %)) shown))
                 :braces    (times #"\{\{|\}\}" article)})]
    (is (= 34 (count told)))
    (is (= [] (remove :same told)) "the words of each article are the words of its blocks, every one")
    (is (= (map :expected-links told) (map :links told)) "every link of the blocks is on the page")
    (is (= (map :expected-post-links told) (map :post-links told)) "every link to a post became the way to its page")
    (is (= (map :expected-tables told) (map :tables told)))
    (is (= (map :expected-headings told) (map :headings told)))
    (is (= 0 (reduce + (map :braces told))) "no placeholder is shown")
    (is (pos? (reduce + (map :post-links told))))
    (is (every? slugs (map :slug told)))
    (println (str "articles 34: blocks " (reduce + (map :blocks told)) ", links " (reduce + (map :links told))
                  ", of which to posts " (reduce + (map :post-links told)) ", tables " (reduce + (map :tables told))
                  ", headings " (reduce + (map :headings told))))))

;; ---------------------------------------------------------------------------------------
;; Listen, Watch and the transcript

(deftest listen-and-watch-appear-only-for-the-files-media-names
  (let [whole (get (all-media @little) "sunbeam")
        html  (fn [entry] (body-of (post-html @little (if entry {"sunbeam" entry} {}) "sunbeam")))]
    (testing "no entry, no player"
      (is (= 0 (times #"<(audio|video|track|details|script)[\s>]|Listen|Watch" (html nil)))))
    (testing "the narration alone"
      (let [page (html (select-keys whole [:mp3]))]
        (is (in-order? page ["<main>"
                             "<section class=\"card player\" id=\"listen\" aria-labelledby=\"listen-title\">"
                             "<h2 id=\"listen-title\">Listen</h2>"
                             "<audio controls preload=\"none\" src=\"../audio/sunbeam.mp3\" aria-label=\"Narration of What is a &quot;sunbeam&quot; &amp; why is 4 &lt; 44?\"></audio>"
                             "<p class=\"player-note\">18 minutes 31 seconds of narration. <a href=\"../audio/sunbeam.mp3\" download>Download the MP3</a> (2.9&nbsp;MB).</p>"
                             "</section>"
                             "<article"]))
        (is (= 0 (times #"<(video|track)[\s>]|Watch" page)))))
    (testing "the video with its poster, its width and height and its captions"
      (let [page (html (dissoc whole :mp3))]
        (is (in-order? page ["<main>"
                             "<section class=\"card player\" id=\"watch\" aria-labelledby=\"watch-title\">"
                             "<h2 id=\"watch-title\">Watch</h2>"
                             "<video controls preload=\"none\" playsinline src=\"../video/sunbeam.mp4\" poster=\"../video/sunbeam.jpg\" width=\"1280\" height=\"720\" aria-label=\"Read-along video of What is a &quot;sunbeam&quot; &amp; why is 4 &lt; 44?\">"
                             "<track kind=\"captions\" src=\"../video/sunbeam.vtt\" srclang=\"en-GB\" label=\"English captions\">"
                             "</video>"
                             "<p class=\"player-note\">A read-along video with captions, 18 minutes 31 seconds.</p>"
                             "</section>"
                             "<article"]))
        (is (= 0 (times #"<audio[\s>]|Listen" page)))))
    (testing "a video that has no poster and no captions yet names neither"
      (let [page (html (select-keys whole [:mp4]))]
        (is (str/includes? page "<video controls preload=\"none\" playsinline src=\"../video/sunbeam.mp4\" width=\"1280\" height=\"720\""))
        (is (= 0 (times #"poster=|<track" page)))
        (is (str/includes? page "<p class=\"player-note\">A read-along video, 18 minutes 31 seconds.</p>"))))
    (testing "captions and a poster without a video show nothing"
      (is (= 0 (times #"<(audio|video|track)[\s>]|poster=" (html (select-keys whole [:vtt :poster]))))))
    (testing "both, the narration first"
      (let [page (html whole)]
        (is (in-order? page ["<h1" "id=\"listen\"" "id=\"watch\"" "<article" "</article>" "<nav class=\"neighbours\""]))
        (is (= 1 (times #"<audio[\s>]" page)))
        (is (= 1 (times #"<video[\s>]" page)))
        (is (= 2 (times #"preload=\"none\"" page)) "each player loads nothing until it is asked")
        (is (= 0 (times #"autoplay" page)))
        (is (= 1 (times #"<h1[\s>]" page)))))))

(deftest the-transcript-shows-the-words-with-their-times
  (binding [common/*build-dir* (in-scratch "transcript" "build")]
    (let [whole (get (all-media @little) "sunbeam")
          html  (fn [entry] (body-of (post-html @little {"sunbeam" entry} "sunbeam")))]
      (testing "a post with no script has no transcript"
        (is (nil? (pages/transcript "sunbeam")))
        (is (= 0 (times #"<details|<script" (html whole)))))
      (write-script! "sunbeam")
      (testing "the utterances are grouped by block, each with its start"
        (is (= {:from   :files
                :groups [{:block nil :utterances [{:id "u001" :show "The opening words of a test." :start 0.0 :kind :opening}]}
                         {:block "b001" :utterances [{:id "u002" :show "A heading & its <mark>" :start 4.4 :kind :heading}]}
                         {:block "b002" :utterances [{:id "u003" :show "The first sentence." :start 22.25 :kind :paragraph}
                                                     {:id "u004" :show "The second sentence." :start 1717.0 :kind :paragraph}]}]}
               (pages/transcript "sunbeam"))))
      (testing "with a video the times move the video"
        (let [page (html whole)]
          (is (in-order? page ["</article>"
                               "<details class=\"card transcript\" id=\"transcript\">"
                               "<summary><h2>Transcript</h2></summary>"
                               "<p class=\"player-note\">The words as the narration reads them. Press a time to play from there.</p>"
                               "<div class=\"said\">"
                               "<p><a href=\"../video/sunbeam.mp4#t=0\" data-t=\"0\" aria-label=\"Play from 0:00\">0:00</a> The opening words of a test.</p>"
                               "</div>"
                               "<div class=\"said\">"
                               "<p class=\"said-heading\"><a href=\"../video/sunbeam.mp4#t=4.4\" data-t=\"4.4\" aria-label=\"Play from 0:04\">0:04</a> A heading &amp; its &lt;mark&gt;</p>"
                               "</div>"
                               "<div class=\"said\">"
                               "<p><a href=\"../video/sunbeam.mp4#t=22.25\" data-t=\"22.25\" aria-label=\"Play from 0:22\">0:22</a> The first sentence.</p>"
                               "<p><a href=\"../video/sunbeam.mp4#t=1717\" data-t=\"1717\" aria-label=\"Play from 28:37\">28:37</a> The second sentence.</p>"
                               "</div>"
                               "</details>"
                               "<nav class=\"neighbours\""
                               "</footer>"
                               "<script>"
                               "</script>"
                               "</body>"]))
          (is (= 1 (times #"<details" page)))
          (is (= 3 (times #"<div class=\"said\">" page)) "one group for each block")
          (is (= 1 (times #"<script" page)) "the one script a page may run")
          (is (not (re-find #"<script[^>]*\ssrc=" page)) "and it is written into the page")
          (is (str/includes? page "document.querySelector(\"video\") || document.querySelector(\"audio\")"))
          (is (< (count (between page "<script>" "</script>")) 800) "it is small")
          (is (= 1 (times #"<h1[\s>]" page)))))
      (testing "with the narration alone the times move the narration"
        (let [page (html (select-keys whole [:mp3]))]
          (is (str/includes? page "<a href=\"../audio/sunbeam.mp3#t=22.25\" data-t=\"22.25\" aria-label=\"Play from 0:22\">0:22</a>"))
          (is (= 1 (times #"<script" page)))))
      (testing "without any media the page has no transcript, since nothing is there to follow"
        (is (= 0 (times #"<details|<script" (body-of (post-html @little {} "sunbeam"))))))
      (testing "before the post is spoken the words stand without times and no script runs"
        (fs/delete (common/timing-file "sunbeam"))
        (let [page (html whole)]
          (is (str/includes? page "<p class=\"player-note\">The words as the narration reads them.</p>"))
          (is (str/includes? page "<p class=\"said-heading\">A heading &amp; its &lt;mark&gt;</p>"))
          (is (= 0 (times #"data-t=|<script" page)))))
      (testing "guide.captions gives the groups once it is written"
        (binding [pages/*from-captions* (delay (fn [slug]
                                                 [{:block "b044" :kind :heading
                                                   :utterances [{:id "u044" :start 44.0 :end 46.0 :show (str "From the captions of " slug) :say "x"}]}]))]
          (is (= {:from :captions :groups [{:block "b044" :utterances [{:id "u044" :show "From the captions of sunbeam" :start 44.0 :kind :heading}]}]}
                 (pages/transcript "sunbeam")))
          (is (str/includes? (html whole) "<p class=\"said-heading\"><a href=\"../video/sunbeam.mp4#t=44\" data-t=\"44\" aria-label=\"Play from 0:44\">0:44</a> From the captions of sunbeam</p>"))))
      (testing "an answer of another structure, or one that throws, leaves the groups to the two files"
        (doseq [answer [(fn [_] {"b001" ["words"]})
                        (fn [_] [{:block "b001" :utterances [{:id "u001" :text "no :show"}]}])
                        (fn [_] (throw (ex-info "a moonbeam" {})))
                        (fn [_] nil)]]
          (binding [pages/*from-captions* (delay answer)]
            (is (= :files (:from (pages/transcript "sunbeam"))))))))))

;; ---------------------------------------------------------------------------------------
;; A copy on another site

(deftest a-media-base-makes-every-media-address-full
  (binding [common/*build-dir* (in-scratch "copy" "build")]
    (write-script! "sunbeam")
    (let [base    "https://example.org/joy/guide/"
          media   (all-media @little)
          page    (post-html @little media "sunbeam" {:media-base base})
          index   (index-html @little media {:media-base base})
          named   (addresses page)
          media?  (fn [{:keys [tag attribute]}] (or (contains? #{"audio" "video" "track"} tag) (= "poster" attribute)))]
      (is (= #{(str base "audio/sunbeam.mp3") (str base "video/sunbeam.mp4") (str base "video/sunbeam.vtt") (str base "video/sunbeam.jpg")}
             (set (map :value (filter media? named))))
          "the audio, the video, the poster and the captions each start with the address")
      (is (str/includes? page (str "<video controls preload=\"none\" playsinline crossorigin=\"anonymous\" src=\"" base "video/sunbeam.mp4\""))
          "captions from another site load only for a video that asks for them this way")
      (is (str/includes? page (str "<a href=\"" base "audio/sunbeam.mp3\" download>Download the MP3</a>")))
      (is (str/includes? page (str "<a href=\"" base "video/sunbeam.mp4#t=22.25\" data-t=\"22.25\"")))
      (is (str/includes? page "<link rel=\"stylesheet\" href=\"../brand.css\">") "the styles are in the copy")
      (is (str/includes? page "href=\"../moonbeam/index.html\"") "and so are the pages")
      (is (str/includes? page "<link rel=\"canonical\" href=\"https://example.org/joy/sunbeam/\">") "the page of the guide stays the canonical one")
      (testing "the index names the feeds and the Raid Lab in full, since a copy has neither"
        (is (str/includes? index (str "<a href=\"" base "feed.xml\">feed.xml</a>")))
        (is (str/includes? index (str "<a href=\"" base "podcast.xml\">podcast.xml</a>")))
        (is (str/includes? index "<a href=\"https://example.org/joy/\">Open the Raid Lab</a>") "the app is one folder above the guide")
        (is (str/includes? index "<a class=\"button\" href=\"sunbeam/index.html\">Start here</a>")))
      (testing "without the option every one of them is relative"
        (is (= #{"../audio/sunbeam.mp3" "../video/sunbeam.mp4" "../video/sunbeam.vtt" "../video/sunbeam.jpg"}
               (set (map :value (filter media? (addresses (post-html @little media "sunbeam")))))))
        (is (not (str/includes? (post-html @little media "sunbeam") "crossorigin")))))))

;; ---------------------------------------------------------------------------------------
;; The index

(deftest the-index-says-what-this-is-and-lists-the-posts-by-pillar
  (binding [common/*public-dir* (in-scratch "index-of-the-little-series")]
    (let [html (index-html @little {} {:voice voice})]
      (is (in-order? html ["<header class=\"page-header\">"
                           "<p class=\"kicker\">V1CT0R10U5</p>"
                           "<h1>Beat 6:50</h1>"
                           "<p class=\"lede\">The Beat 6:50 series, read, heard and watched: 3 posts by Dr. Thomas Ager.</p>"
                           "<p class=\"lede\">A little series about light, made for a test &amp; read by nobody.</p>"
                           "</header>"
                           "<main>"
                           "<h2>Three ways in</h2>"
                           "<li><strong>Read</strong> each post as an article on its own page.</li>"
                           "<li><strong>Listen</strong> to each post as narration, on its page or in a podcast app.</li>"
                           "<li><strong>Watch</strong> each post as a read-along video with captions.</li>"
                           "<a class=\"button\" href=\"sunbeam/index.html\">Start here</a>"
                           "<h2>Feeds</h2>"
                           "The article feed is <a href=\"feed.xml\">feed.xml</a> and the podcast feed is <a href=\"podcast.xml\">podcast.xml</a>."
                           "<h2 id=\"pillar-light\">Light &amp; Warmth</h2>"
                           "<p class=\"lede\">What does the sun give? Light &amp; warmth.</p>"
                           "<ol class=\"posts\" role=\"list\">"
                           "<li class=\"card post-card\">"
                           "<h3><a href=\"sunbeam/index.html\">What is a \"sunbeam\" &amp; why is 4 &lt; 44?</a></h3>"
                           "<p>The excerpt of sunbeam, with 4 &lt; 44 &amp; \"joy\".</p>"
                           "<p class=\"post-meta\">Post 1</p>"
                           "<h3><a href=\"moonbeam/index.html\">What is a moonbeam?</a></h3>"
                           "<p class=\"post-meta\">Post 2</p>"
                           "</ol>"
                           "<h2 id=\"pillar-night\">Night</h2>"
                           "<h3><a href=\"lantern/index.html\">Who carries the lantern?</a></h3>"
                           "<p class=\"post-meta\">Post 3</p>"
                           "<h2>The Raid Lab</h2>"
                           "<a href=\"../index.html\">Open the Raid Lab</a>"
                           "</main>"
                           "<footer>"
                           "<p>Written by Dr. Thomas Ager.</p>"
                           (str "<p>" voice "</p>")
                           "<a href=\"https://example.org/repository\">The source of the series on GitHub</a>"
                           "</footer>"]))
      (is (= 1 (times #"<h1[\s>]" html)))
      (is (= 1 (times #"class=\"button\"" html)) "one button, the one action of the page")
      (is (= 3 (times #"<li class=\"card post-card\">" html)))
      (is (= 0 (times #"of audio|<script|<audio|<video" (body-of html)))))
    (testing "a post that is spoken shows its minutes, and the index counts what can be heard and watched"
      (let [media (-> (all-media @little)
                      (update "lantern" dissoc :mp3)
                      (update "moonbeam" dissoc :mp4))
            html  (index-html @little media)]
        (is (str/includes? html "<p class=\"post-meta\">Post 1, 19 minutes of audio</p>"))
        (is (str/includes? html "<p class=\"post-meta\">Post 2, 19 minutes of audio</p>"))
        (is (str/includes? html "<p class=\"post-meta\">Post 3</p>"))
        (is (str/includes? html "in a podcast app. 2 narrations, 37 minutes in all.</li>"))
        (is (str/includes? html "with captions. 2 videos, 37 minutes in all.</li>"))))
    (testing "a pillar that has no post is left out"
      (let [html (index-html (update @little :pillars conj {:id "dawn" :title "Dawn" :description "What comes after?"}) {})]
        (is (not (str/includes? html "Dawn")))))))

(deftest the-index-of-the-series-lists-34-posts-in-reading-order
  (let [html   (index-html @series (all-media @series))
        listed (map second (re-seq #"<h3><a href=\"([a-z0-9-]+)/index\.html\">" html))]
    (is (= (map :slug (:posts @series)) listed) "every post has a card, in reading order")
    (is (= (map #(str "pillar-" (:id %)) (:pillars @series)) (map second (re-seq #"<h2 id=\"([a-z0-9-]+)\">" html)))
        "the pillars stand in reading order")
    (is (= 34 (times #"minutes? of audio</p>" html)))
    (is (str/includes? html (str "<a class=\"button\" href=\"" (get-in @series [:site :hub]) "/index.html\">Start here</a>")))
    (is (str/includes? html "<p class=\"lede\">The Beat 6:50 series, read, heard and watched: 34 posts by Dr. Thomas Ager.</p>"))
    (is (str/includes? html "<h2 id=\"pillar-beat-650\">Start Here (series hub)</h2>"))
    (is (str/includes? html "<h2 id=\"pillar-practice\">Practice &amp; Consistency</h2>"))
    (doseq [post (:posts @series)]
      (is (str/includes? html (str "<p>" (common/escape-html (:excerpt post)) "</p>")) (str "the excerpt of " (:slug post))))))

;; ---------------------------------------------------------------------------------------
;; The stage

(deftest the-stage-writes-35-pages-and-writes-a-page-again-only-when-it-changed
  (binding [common/*build-dir*  (in-scratch "stage" "build")
            common/*public-dir* (in-scratch "stage" "public")]
    (let [opts      {:manifest @series :media {} :voice nil}
          text-of   (fn [rel] (common/read-text (common/public-path rel)))
          did       (fn [run] (frequencies (map :did (:pages run))))
          first-run (pages/make! opts)
          numbers   (pages/tally first-run)
          files     (cons "index.html" (map #(common/public-rel :page (:slug %)) (:posts @series)))
          before    (into {} (map (juxt identity text-of)) files)]
      (is (= {:written 35} (did first-run)))
      (is (= {:pages 35 :written 35 :unchanged 0 :audio 0 :video 0 :transcript 0 :from #{}}
             (dissoc numbers :largest :bytes)))
      (is (= (:bytes (:largest numbers)) (apply max (map #(count (.getBytes ^String % "UTF-8")) (vals before))))
          "the largest page is counted in the bytes it has on disk")
      (is (= (:bytes numbers) (reduce + (map #(count (.getBytes ^String % "UTF-8")) (vals before)))))
      (is (every? some? (vals before)) "all 35 pages are there")
      (is (= {"brand.css" true "guide.css" true} (:styles first-run)))
      (is (= (common/read-text common/brand-css) (text-of "brand.css")) "brand.css is a copy of the brand's file")
      (is (= (common/read-text pages/guide-css) (text-of "guide.css")))
      (is (= [] (:removed first-run)))
      (testing "what the task prints"
        (let [printed (with-out-str (#'pages/report first-run))]
          (is (str/includes? printed "pages 35, written 35, unchanged since the last run 0\n"))
          (is (str/includes? printed (str "largest page " (:bytes (:largest numbers)) " bytes, " (:file (:largest numbers)))))
          (is (str/includes? printed "with audio 0, with video 0, with transcript 0\n"))
          (is (str/includes? printed "brand.css written, "))
          (is (str/includes? printed "guide.css written, "))))
      (testing "a second run writes nothing and changes no byte"
        (let [second-run (pages/make! opts)]
          (is (= {:kept 35} (did second-run)))
          (is (= {"brand.css" false "guide.css" false} (:styles second-run)))
          (is (= before (into {} (map (juxt identity text-of)) files)))
          (is (str/includes? (with-out-str (#'pages/report second-run)) "pages 35, written 0, unchanged since the last run 35\n"))))
      (testing "a narration that arrives writes its page and the index again, and no other"
        (let [slug  (:slug (nth (:posts @series) 22))
              media {slug {:mp3 {:path (common/public-rel :mp3 slug) :bytes 1717 :seconds 44.0}}}
              run   (pages/make! (assoc opts :media media))]
          (is (= {:written 2 :kept 33} (did run)))
          (is (= #{"index.html" (common/public-rel :page slug)} (set (map :file (filter #(= :written (:did %)) (:pages run))))))
          (is (= 1 (:audio (pages/tally run))))
          (is (str/includes? (text-of (common/public-rel :page slug)) "<audio controls preload=\"none\""))
          (is (= {:written 2 :kept 33} (did (pages/make! opts))) "and its going writes the same two back")))
      (testing "a page that was changed by another hand is written again"
        (let [rel (common/public-rel :page (:slug (nth (:posts @series) 26)))]
          (spit (common/public-path rel) "a moonbeam fell on this page" :encoding "UTF-8")
          (fs/delete (common/public-path "index.html"))
          (let [run (pages/make! opts)]
            (is (= {:written 2 :kept 33} (did run)))
            (is (= (get before rel) (text-of rel)))
            (is (= (get before "index.html") (text-of "index.html"))))))
      (testing "another voice writes every page again"
        (let [run (pages/make! (assoc opts :voice voice))]
          (is (= {:written 35} (did run)))
          (is (every? #(str/includes? (text-of %) (str "<p>" voice "</p>")) files))
          (is (= {:written 35} (did (pages/make! opts))))
          (is (= before (into {} (map (juxt identity text-of)) files)) "and the first voice gives the first bytes back")))
      (testing "the page of a post that is gone is taken away, and nothing else is"
        (let [gone   (common/public-path "moonbeam-1717" "index.html")
              other  (common/public-path "audio" "index.html")
              shared (common/public-path "lantern-44" "index.html")]
          (common/write-text! gone (str/replace (get before "index.html") "Beat 6:50" "Moonbeam 1717"))
          (common/write-text! other "<html>a page this stage never made</html>")
          (common/write-text! shared (get before "index.html"))
          (common/write-text! (common/public-path "lantern-44" "candle.txt") "another file in the folder of a page")
          (let [run (pages/make! opts)]
            (is (= ["lantern-44" "moonbeam-1717"] (:removed run)))
            (is (not (fs/exists? (fs/parent gone))) "the folder goes with its page when nothing else is in it")
            (is (fs/exists? other) "a page this stage did not make stays")
            (is (not (fs/exists? shared)))
            (is (fs/exists? (common/public-path "lantern-44" "candle.txt")) "and so does every other file")
            (is (str/includes? (with-out-str (#'pages/report run)) "pages of posts that are gone, taken away: lantern-44, moonbeam-1717\n")))))
      (testing "a folder where another hand's first page lies is left untouched"
        (let [out    (in-scratch "stage" "the-first-page-of-another-site")
              theirs "<!doctype html><html><head><title>V1CT0R10U5</title></head><body><h1>V1CT0R10U5</h1></body></html>\n"]
          (common/write-text! (str (fs/path out "index.html")) theirs)
          (is (= (str (fs/path out "index.html") " is there and bb guide:pages did not write it. The pages of the guide go to a folder of their own.")
                 (try (pages/make! (assoc opts :out out)) nil
                      (catch clojure.lang.ExceptionInfo e (when (:stop (ex-data e)) (ex-message e))))))
          (is (= theirs (common/read-text (fs/path out "index.html"))))
          (is (= ["index.html"] (map fs/file-name (fs/list-dir out))) "and nothing was written beside it")))
      (testing "another folder has pages and styles of its own and a memory of its own"
        (let [out (in-scratch "stage" "another-folder")
              run (pages/make! (assoc opts :out out :media-base "https://example.org/joy/"))]
          (is (= {:written 35} (did run)))
          (is (= out (:out run)))
          (is (= {"brand.css" true "guide.css" true} (:styles run)))
          (is (every? #(fs/exists? (fs/path out %)) (concat files ["brand.css" "guide.css"])))
          (is (= {:kept 35} (did (pages/make! (assoc opts :out out :media-base "https://example.org/joy/")))))
          (is (= {:kept 35} (did (pages/make! opts))) "and the guide's own folder was left as it was")
          (is (= 2 (count (fs/glob (common/build-path "hashes") "pages*.edn"))) "one memory for each folder"))))))

(deftest the-options-are-two
  (is (= {} (pages/options [])))
  (is (= {:out (str (fs/absolutize "sunbeam"))} (pages/options ["--out" "sunbeam"])))
  (is (= {:out (str (fs/normalize (fs/absolutize "joy/../sunbeam")))} (pages/options ["--out=joy/../sunbeam"])))
  (is (= {:media-base "https://example.org/joy/"} (pages/options ["--media-base" "https://example.org/joy"]))
      "the address always ends with a slash")
  (is (= {:out "/tmp/sunbeam-22" :media-base "https://example.org/joy/"}
         (pages/options ["--media-base=https://example.org/joy/" "--out" "/tmp/sunbeam-22"])))
  (let [stopped (fn [& words] (try (pages/options words) nil
                                   (catch clojure.lang.ExceptionInfo e (when (:stop (ex-data e)) (ex-message e)))))]
    (is (= "bb guide:pages takes --out FOLDER and --media-base ADDRESS, and was given --moonbeam." (stopped "--moonbeam")))
    (is (= "bb guide:pages takes --out FOLDER and --media-base ADDRESS, and was given sunbeam." (stopped "sunbeam")))
    (is (= "--out has nothing after it." (stopped "--out")))
    (is (= "--out names no folder." (stopped "--out=")))
    (is (= "--media-base is \"example.org/joy\", which is no full web address such as https://example.org/guide/."
           (stopped "--media-base" "example.org/joy")))))

(deftest the-task-writes-into-another-folder-and-says-what-it-did
  (let [build  (in-scratch "task" "build")
        public (in-scratch "task" "public")
        out    (in-scratch "task" "copy of the pages")
        _      (binding [common/*build-dir* build]
                 (common/write-edn! (common/manifest-file) @little))
        run    (fn [& words]
                 (common/run-command
                  [bb "-cp" (common/in-root "publish" "src") "-e"
                   (str "(require 'guide.common 'guide.pages)"
                        "(binding [guide.common/*build-dir* " (pr-str build) " guide.common/*public-dir* " (pr-str public) "]"
                        "  (apply guide.pages/-main " (pr-str (vec words)) "))")]
                  {:dir @scratch}))]
    (testing "with both options"
      (let [answer  (run "--out" out "--media-base" "https://example.org/joy/")
            sizes   (into {} (map (fn [rel] [rel (fs/size (fs/path out rel))]))
                          ["index.html" "sunbeam/index.html" "moonbeam/index.html" "lantern/index.html"])
            largest (key (apply max-key val sizes))]
        (is (= 0 (:exit answer)) (:err answer))
        (is (= "" (:err answer)))
        (is (= ["pages 4, written 4, unchanged since the last run 0"
                (str "largest page " (sizes largest) " bytes, " largest ", and all pages together " (reduce + (vals sizes)) " bytes")
                "with audio 0, with video 0, with transcript 0"
                (str "brand.css written, " (fs/size common/brand-css) " bytes")
                (str "guide.css written, " (fs/size pages/guide-css) " bytes")
                "folder copy of the pages"]
               (str/split-lines (:out answer))))
        (is (str/includes? (common/read-text (fs/path out "index.html")) "<a href=\"https://example.org/joy/feed.xml\">feed.xml</a>"))
        (is (not (fs/exists? public)) "the public folder was not written to")
        (is (= "pages 4, written 0, unchanged since the last run 4"
               (first (str/split-lines (:out (run "--out" out "--media-base" "https://example.org/joy/"))))))))
    (testing "an option it does not know ends the task with one sentence and 1"
      (is (= {:exit 1 :out "" :err "bb guide:pages takes --out FOLDER and --media-base ADDRESS, and was given --moonbeam.\n"}
             (run "--moonbeam"))))
    (testing "without a manifest it says in one sentence what to run"
      (binding [common/*build-dir* (in-scratch "task" "empty-build")]
        (is (= "publish/build/manifest.edn is not written yet. Run bb guide:manifest first."
               (try (pages/make! {}) (catch clojure.lang.ExceptionInfo e (when (:stop (ex-data e)) (ex-message e))))))))))

;; ---------------------------------------------------------------------------------------
;; guide.css

(def ^:private named-colours
  "The colours CSS knows by name. None of them may stand in guide.css."
  (set (str/split "aliceblue antiquewhite aqua aquamarine azure beige bisque black blanchedalmond blue blueviolet brown burlywood cadetblue chartreuse chocolate coral cornflowerblue cornsilk crimson cyan darkblue darkcyan darkgoldenrod darkgray darkgreen darkgrey darkkhaki darkmagenta darkolivegreen darkorange darkorchid darkred darksalmon darkseagreen darkslateblue darkslategray darkslategrey darkturquoise darkviolet deeppink deepskyblue dimgray dimgrey dodgerblue firebrick floralwhite forestgreen fuchsia gainsboro ghostwhite gold goldenrod gray green greenyellow grey honeydew hotpink indianred indigo ivory khaki lavender lavenderblush lawngreen lemonchiffon lightblue lightcoral lightcyan lightgoldenrodyellow lightgray lightgreen lightgrey lightpink lightsalmon lightseagreen lightskyblue lightslategray lightslategrey lightsteelblue lightyellow lime limegreen linen magenta maroon mediumaquamarine mediumblue mediumorchid mediumpurple mediumseagreen mediumslateblue mediumspringgreen mediumturquoise mediumvioletred midnightblue mintcream mistyrose moccasin navajowhite navy oldlace olive olivedrab orange orangered orchid palegoldenrod palegreen paleturquoise palevioletred papayawhip peachpuff peru pink plum powderblue purple rebeccapurple red rosybrown royalblue saddlebrown salmon sandybrown seagreen seashell sienna silver skyblue slateblue slategray slategrey snow springgreen steelblue tan teal thistle tomato turquoise violet wheat white whitesmoke yellow yellowgreen"
                  #" ")))

(defn- brand-variables
  "The colours of brand.css by scheme, {:light {\"paper\" \"#f5f2ea\"} :dark {}}."
  []
  (let [css    (common/read-text common/brand-css)
        of     (fn [block] (into {} (map (fn [[_ k v]] [k v])) (re-seq #"--([a-z-]+):\s*(#[0-9a-fA-F]{6})" block)))]
    {:light (of (between css ":root {" "}"))
     :dark  (of (between css ":root[data-theme=\"dark\"] {" "}"))}))

(defn- channels [hex]
  (mapv #(Integer/parseInt (subs hex % (+ % 2)) 16) [1 3 5]))

(defn- luminance
  "The relative luminance of a colour given as three channels from 0 to 255, as WCAG defines it."
  [rgb]
  (let [linear (fn [c] (let [c (/ c 255.0)] (if (<= c 0.04045) (/ c 12.92) (Math/pow (/ (+ c 0.055) 1.055) 2.4))))
        [r g b] (map linear rgb)]
    (+ (* 0.2126 r) (* 0.7152 g) (* 0.0722 b))))

(defn- contrast [one other]
  (let [[light dark] (sort > [(luminance one) (luminance other)])]
    (/ (+ light 0.05) (+ dark 0.05))))

(defn- mixed
  "Two colours mixed the way color-mix(in srgb) mixes them, share of the first in hundredths."
  [one other share]
  (mapv (fn [a b] (+ (* a (/ share 100.0)) (* b (- 1 (/ share 100.0))))) one other))

(deftest guide-css-takes-every-colour-from-the-brand
  (let [css       (common/read-text pages/guide-css)
        bare      (str/replace css #"(?s)/\*.*?\*/" "")
        values    (str/replace bare #"var\(--[a-z-]+\)" "")
        used      (set (map second (re-seq #"var\(--([a-z-]+)\)" bare)))
        {:keys [light dark]} (brand-variables)]
    (is (some? css) "v1ct0r10u5/guide.css is there")
    (is (= #{"stone" "stone-soft" "paper" "card" "aquamarine" "ruby" "line"} (set (keys light)) (set (keys dark)))
        "brand.css names seven colours for each scheme")
    (is (seq used))
    (is (every? (set (keys light)) used) (str "every variable guide.css reads is one of brand.css: " (sort used)))
    (is (= [] (vec (re-seq #"#[0-9a-fA-F]{3,8}\b" values))) "no colour written as a number")
    (is (= [] (vec (re-seq #"(?i)\b(?:rgba?|hsla?|hwb|lab|lch|oklab|oklch|color)\(" values))) "no colour written as a function of numbers")
    (is (= [] (vec (filter named-colours (re-seq #"[a-z]+" (str/lower-case (str/replace values #"[a-z-]+\s*:" " ")))))) "no colour written by its name")
    (is (not (re-find #"@import|url\(" bare)) "it asks for no other file")
    (testing "words stand 4.5 to 1 against what is behind them, in the light and in the dark scheme"
      (let [share (some->> (re-find #"a \{ color: color-mix\(in srgb, var\(--aquamarine\) (\d+)%, var\(--stone\)\); \}" bare) second parse-long)]
        (is (some? share) "links take aquamarine mixed with stone")
        (is (str/includes? bare (str ".button { background: color-mix(in srgb, var(--aquamarine) " share "%, var(--stone)); }")))
        (doseq [[scheme colours] {"light" light "dark" dark}
                :let [colour (fn [k] (channels (get colours k)))
                      link   (mixed (colour "aquamarine") (colour "stone") share)
                      rounds (fn [x] (/ (Math/round (* 100.0 x)) 100.0))
                      pairs  {"words on paper"            [(colour "stone") (colour "paper")]
                              "words on a card"           [(colour "stone") (colour "card")]
                              "small words on paper"      [(colour "stone-soft") (colour "paper")]
                              "small words on a card"     [(colour "stone-soft") (colour "card")]
                              "a link on paper"           [link (colour "paper")]
                              "a link on a card"          [link (colour "card")]
                              "the words of the button"   [(colour "card") link]}]]
          (doseq [[what [front behind]] pairs]
            (is (<= 4.5 (contrast front behind)) (str what " in the " scheme " scheme: " (rounds (contrast front behind)) " to 1")))
          (println (str "contrast in the " scheme " scheme: "
                        (str/join ", " (for [[what [front behind]] (sort pairs)] (str what " " (rounds (contrast front behind)))))
                        ", and aquamarine unmixed on paper " (rounds (contrast (colour "aquamarine") (colour "paper"))))))))))

;; ---------------------------------------------------------------------------------------
;; Every page of the series, with all its media

(deftest a-page-asks-nothing-of-another-site-and-runs-one-small-script-at-most
  (binding [common/*build-dir* (in-scratch "whole" "build")]
    (doseq [post (:posts @series)]
      (write-script! (:slug post)))
    (let [media (all-media @series)
          texts (cons (index-html @series media {:voice voice})
                      (map #(post-html @series media (:slug %) {:voice voice}) (:posts @series)))
          told  (for [html texts
                      :let [named (addresses html)]]
                  {:h1         (times #"<h1[\s>]" html)
                   :loads      (filter loads? named)
                   :scripts    (scripts-that-run html)
                   :outside    (from-another-site html)
                   :unbalanced (unbalanced html)
                   :styles     (map :value (filter #(= "stylesheet" (:rel %)) named))
                   :players    (times #"<(audio|video)\s" html)
                   :unasked    (times #"<(audio|video) controls preload=\"none\"" html)
                   :labelled   (times #"<(audio|video)\s[^>]*aria-label=\"[^\"]+\"" html)
                   :tracks     (times #"<track kind=\"captions\" src=\"[^\"]+\" srclang=\"en-GB\" label=\"English captions\">" html)
                   :posters    (times #"<video\s[^>]*poster=\"[^\"]+\" width=\"1280\" height=\"720\"" html)
                   :details    (times #"<details" html)
                   :handlers   (times #"\son[a-z]+=\"" html)
                   :inline     (times #"\sstyle=\"" html)
                   :cookies    (times #"document\.cookie|localStorage|sessionStorage" html)
                   :braces     (times #"\{\{|\}\}" (body-of html))})]
      (is (= 35 (count told)))
      (is (= (repeat 35 1) (map :h1 told)) "each page has exactly one h1")
      (is (= [] (mapcat :outside told)) "no page fetches anything from another site")
      (is (= [] (keep :unbalanced told)) "every element that is opened is closed in its turn")
      (is (= (cons ["brand.css" "guide.css"] (repeat 34 ["../brand.css" "../guide.css"])) (map :styles told))
          "every page links brand.css first and guide.css second")
      (is (= (cons 0 (repeat 34 1)) (map :scripts told)) "the index runs no script and a post's page the one that moves the video")
      (is (= (cons 0 (repeat 34 2)) (map :players told)))
      (is (= (map :players told) (map :unasked told)) "every player loads nothing until it is asked")
      (is (= (map :players told) (map :labelled told)) "every player has a label a screen reader says")
      (is (= (cons 0 (repeat 34 1)) (map :tracks told)) "every video has its captions")
      (is (= (cons 0 (repeat 34 1)) (map :posters told)) "every video has its poster, its width and its height")
      (is (= (cons 0 (repeat 34 1)) (map :details told)) "every post's page has its transcript")
      (is (= 0 (reduce + (map :handlers told))) "no script hides in an attribute")
      (is (= 0 (reduce + (map :inline told))) "no style is written into an element")
      (is (= 0 (reduce + (map :cookies told))) "nothing is kept in the browser")
      (is (= 0 (reduce + (map :braces told))) "no placeholder is shown")
      (println (str "pages with all their media 35: players " (reduce + (map :players told)) ", captions tracks " (reduce + (map :tracks told))
                    ", transcripts " (reduce + (map :details told)) ", scripts " (reduce + (map :scripts told))
                    ", addresses that load something " (reduce + (map (comp count :loads) told)) ", of which from another site "
                    (count (mapcat :outside told)))))))

;; ---------------------------------------------------------------------------------------
;; v1ct0r10u5 as it lies on disk

(defn- contract-names
  "The files of the public folder that the contract names and another stage writes."
  [manifest]
  (into #{"feed.xml" "podcast.xml" "sitemap.xml" "cover.jpg" "manifest.json"}
        (mapcat (fn [{:keys [slug]}] (map #(common/public-rel % slug) [:mp3 :mp4 :vtt :poster])))
        (:posts manifest)))

(defn- judge-addresses
  "What every relative address of one page points at. folder is the public folder, rel the
  place of the page in it."
  [folder rel html named]
  (let [ids (set (map second (re-seq #"\sid=\"([^\"]+)\"" html)))]
    (for [{:keys [value] :as address} (addresses html)
          :when (not (full? value))
          :let  [[path fragment] (str/split value #"#" 2)]]
      (assoc address :page rel
             :points-at
             (cond
               (str/starts-with? value "/") :the-root-of-a-site
               (str/blank? path)            (if (contains? ids fragment) :a-place-on-the-page :nothing)
               :else
               (let [target  (fs/normalize (fs/path (fs/parent (fs/path folder rel)) path))
                     target  (if (str/ends-with? path "/") (fs/path target "index.html") target)
                     inside  (when (fs/starts-with? target folder) (str (fs/unixify (fs/relativize folder target))))]
                 (cond
                   (and (fs/regular-file? target) fragment (str/ends-with? (str target) ".html"))
                   (if (str/includes? (common/read-text target) (str " id=\"" fragment "\"")) :a-file-that-exists :nothing)

                   (fs/regular-file? target)  :a-file-that-exists
                   (contains? named inside)   :a-file-the-contract-names
                   :else                      :nothing)))))))

(defn- on-disk
  "The 35 pages of the public folder as they lie on disk, [{:rel :html}], the index first."
  [manifest]
  (for [rel (cons (common/public-rel :index) (map #(common/public-rel :page (:slug %)) (:posts manifest)))]
    {:rel rel :html (common/read-text (common/public-path rel))}))

(deftest the-judge-of-addresses-tells-what-each-points-at
  (let [folder (fs/path (in-scratch "judge" "public"))
        page   "sunbeam/index.html"
        html   (str "<a id=\"here\" href=\"#here\">one</a><a href=\"#gone\">two</a>"
                    "<a href=\"../index.html\">three</a><a href=\"../index.html#pillar-light\">four</a>"
                    "<a href=\"../index.html#pillar-gone\">five</a><a href=\"../moonbeam/index.html\">six</a>"
                    "<audio src=\"../audio/sunbeam.mp3\"></audio>"
                    "<video src=\"../video/comet.mp4\" poster=\"../video/sunbeam.jpg\"></video>"
                    "<a href=\"/moonbeam/\">seven</a><a href=\"https://example.org/sky\">eight</a>"
                    "<a href=\"../feed.xml\">nine</a><a href=\"../../outside.html\">ten</a>")]
    (common/write-text! (str (fs/path folder "index.html")) "<h2 id=\"pillar-light\">Light</h2>")
    (common/write-text! (str (fs/path folder page)) html)
    (is (= [["#here" :a-place-on-the-page]
            ["#gone" :nothing]
            ["../index.html" :a-file-that-exists]
            ["../index.html#pillar-light" :a-file-that-exists]
            ["../index.html#pillar-gone" :nothing]
            ["../moonbeam/index.html" :nothing]
            ["../audio/sunbeam.mp3" :a-file-the-contract-names]
            ["../video/comet.mp4" :nothing]
            ["../video/sunbeam.jpg" :a-file-the-contract-names]
            ["/moonbeam/" :the-root-of-a-site]
            ["../feed.xml" :a-file-the-contract-names]
            ["../../outside.html" :nothing]]
           (map (juxt :value :points-at) (judge-addresses folder page html (contract-names @little))))
        "a file that exists, a file the contract names and a place on the page pass, and everything else is told")))

(deftest the-public-folder-has-the-index-and-a-page-for-each-post
  (let [manifest (common/manifest)
        folder   (fs/normalize (fs/absolutize common/*public-dir*))
        found    (on-disk manifest)
        absent   (map :rel (remove :html found))]
    (is (= 34 (count (:posts manifest))))
    (is (= 35 (count found)))
    (is (= [] absent) "all 35 pages exist; bb guide:pages writes them")
    (when (empty? absent)
      (let [judged (mapcat (fn [{:keys [rel html]}] (judge-addresses folder rel html (contract-names manifest))) found)
            by     (frequencies (map :points-at judged))]
        (is (= (repeat 35 1) (map #(times #"<h1[\s>]" (:html %)) found)) "each page has exactly one h1")
        (is (= [] (map :rel (filter #(re-find #"\{\{|\}\}" (body-of (:html %))) found))) "no page has the text of a placeholder in two curly braces")
        (is (= [] (map #(select-keys % [:page :tag :attribute :value]) (remove #(contains? #{:a-file-that-exists :a-file-the-contract-names :a-place-on-the-page} (:points-at %)) judged)))
            "every relative link and source points at a file that exists or at a file the contract names")
        (is (pos? (get by :a-file-that-exists 0)))
        (is (= (cons ["brand.css" "guide.css"] (repeat 34 ["../brand.css" "../guide.css"]))
               (map (fn [{:keys [html]}] (map :value (filter #(= "stylesheet" (:rel %)) (addresses html)))) found))
            "every page links brand.css first and guide.css second")
        (is (= (common/read-text common/brand-css) (common/read-text (common/public-path (common/public-rel :brand-css))))
            "brand.css in the public folder is a copy of publish/brand/brand.css")
        (is (= [] (for [{:keys [rel html]} found
                        {:keys [tag value]} (from-another-site html)]
                    [rel tag value]))
            "no page fetches anything from another site")
        (is (every? #(<= (scripts-that-run (:html %)) 1) found)
            "a page runs one script at most, the one that moves the video")
        (is (= [] (for [{:keys [rel html]} found
                        :let [tag (unbalanced html)]
                        :when tag]
                    [rel tag]))
            "every element that is opened is closed in its turn")
        (println (str "pages on disk 35: relative addresses " (count judged)
                      ", to a file that exists " (get by :a-file-that-exists 0)
                      ", to a file the contract names and another stage writes " (get by :a-file-the-contract-names 0)
                      ", to a place on the same page " (get by :a-place-on-the-page 0)
                      ", to nothing " (get by :nothing 0)))))))

(deftest every-page-folder-of-the-public-folder-is-the-page-of-a-post
  (let [slugs  (set (map :slug (:posts (common/manifest))))
        others (for [folder (fs/list-dir common/*public-dir*)
                     :when (and (fs/directory? folder) (fs/exists? (fs/path folder "index.html"))
                                (not (contains? slugs (fs/file-name folder))))]
                 (fs/file-name folder))]
    (is (= [] others) "no page of a post that is gone is left behind")))

(deftest the-pages-on-disk-are-the-pages-the-stage-writes-now
  (binding [pages/*from-captions* captions-of-this-machine]
    (let [manifest (common/manifest)
          media    (common/media)
          made     (cons (pages/page-of-index manifest media {})
                         (map #(pages/page-of-post manifest media {} %) (:posts manifest)))
          older    (vec (for [[page {:keys [rel html]}] (map vector made (on-disk manifest))
                              :when (not= html (pages/page-text page))]
                          rel))]
      (is (= [] older) "a page is older than what it is made from; bb guide:pages writes it again"))))

;; ---------------------------------------------------------------------------------------
;; The width of a page in a window, measured by the browser

(defn- measure
  "Opens every file in a frame of the given width inside one page of the browser, opens
  what a page keeps closed, and returns for each what the browser measured: the width of
  the window the page is in, :window, and the width its content takes, :wide."
  [files width]
  (let [harness (in-scratch (str "measure-" width ".html"))
        frames  (str/join "\n" (map #(str "<iframe src=\"" (common/escape-attribute (str (.toUri (fs/path %)))) "\"></iframe>") files))
        _       (common/write-text!
                 harness
                 (str "<!doctype html>\n<html><head><meta charset=\"utf-8\">\n"
                      "<style>html,body{margin:0}iframe{display:block;border:0;width:" width "px;height:915px}</style></head><body>\n"
                      "<pre id=\"result\"></pre>\n" frames "\n"
                      "<script>\n"
                      "addEventListener(\"load\", function () {\n"
                      "  var out = [];\n"
                      "  document.querySelectorAll(\"iframe\").forEach(function (frame) {\n"
                      "    try {\n"
                      "      var page = frame.contentDocument, root = page.documentElement;\n"
                      "      page.querySelectorAll(\"details\").forEach(function (d) { d.open = true; });\n"
                      "      out.push({ window: frame.contentWindow.innerWidth, wide: Math.max(root.scrollWidth, page.body.scrollWidth), h1: page.querySelectorAll(\"h1\").length });\n"
                      "    } catch (e) { out.push({ error: String(e) }); }\n"
                      "  });\n"
                      "  document.getElementById(\"result\").textContent = JSON.stringify(out);\n"
                      "});\n"
                      "</script></body></html>\n"))
        answer  (common/run-command [(common/browser) "--headless=new" "--no-sandbox" "--hide-scrollbars" "--disable-gpu"
                                     (str "--window-size=" width ",915") "--allow-file-access-from-files"
                                     "--virtual-time-budget=20000" "--dump-dom" (str (.toUri (fs/path harness)))]
                                    {:timeout 180000})
        result  (some-> (re-find #"(?s)<pre id=\"result\">(.*?)</pre>" (:out answer)) second common/html->text)]
    (if (and (zero? (:exit answer)) (not (str/blank? result)))
      (mapv #(assoc %2 :file (str %1)) files (json/parse-string result true))
      (throw (ex-info (str "The browser did not measure the pages: exit " (:exit answer) ", " (:err answer)) {})))))

(deftest no-page-is-wider-than-a-window-of-412-pixels
  (if-not (fs/exists? (common/browser))
    (println (str "The browser " (common/browser) " is not on this machine, so the width of the pages was not measured"))
    (let [manifest (common/manifest)
          rels     (cons (common/public-rel :index) (map #(common/public-rel :page (:slug %)) (:posts manifest)))
          real     (mapv common/public-path rels)
          with-all (binding [common/*build-dir*  (in-scratch "width" "build")
                             common/*public-dir* (in-scratch "width" "public")]
                     (doseq [post (:posts manifest)]
                       (write-script! (:slug post)))
                     (pages/make! {:manifest manifest :media (all-media manifest) :voice voice})
                     (mapv common/public-path rels))]
      (testing "the measure tells a page that is too wide"
        (let [too-wide (in-scratch "width" "too-wide.html")]
          (common/write-text! too-wide (str "<!doctype html>\n<html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"></head>"
                                            "<body style=\"margin:0\"><h1>A moonbeam</h1><div style=\"width:1717px\">too wide</div></body></html>\n"))
          (is (= [{:window 412 :wide 1717 :h1 1 :file too-wide}] (measure [too-wide] 412)))))
      (is (every? fs/exists? real) "all 35 pages exist; bb guide:pages writes them")
      (when (every? fs/exists? real)
        (doseq [[what files width] [["the pages on disk" real 412]
                                    ["the pages with every player and the transcript open" with-all 412]
                                    ["the pages on disk" real 320]
                                    ["the pages with every player and the transcript open" with-all 320]]]
          (let [measured (measure files width)
                wider    (filter #(or (:error %) (> (:wide %) (:window %))) measured)]
            (is (= 35 (count measured)))
            (is (= #{width} (set (map :window measured))) (str "each page is laid out for a window of " width " pixels"))
            (is (= [] (map #(select-keys % [:file :window :wide :error]) wider)) (str what " are no wider than a window of " width " pixels"))
            (is (= #{1} (set (map :h1 measured))) "and the browser finds one h1 on each")
            (println (str what " at " width " pixels: " (count measured) " measured, widest content "
                          (apply max (map #(or (:wide %) 0) measured)) " pixels, wider than the window " (count wider)))))))))
