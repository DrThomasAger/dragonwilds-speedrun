(ns guide.feeds
  "Feature 7 of the public guide, Feeds And Discovery.

  Writes what lets a reader, a podcast app and a search engine find the guide:
    feed.xml      RSS 2.0, one item for each post in reading order, with its whole article
    podcast.xml   RSS 2.0 with the itunes namespace, one item for each post that has an MP3
    sitemap.xml   the index and every post's page, with the video of each post that has one
    cover.jpg     the cover, 3000 by 3000 pixels, drawn by the browser in the brand's colours
  and publish/published.edn, the moment each post was first public.

  guide.pages calls head-lines for the head of every page, which gives the links to the two
  feeds and the structured data of that page.

  The dates are written once. The first run gives the first post :first-moment and each
  next post one minute more, in reading order, so an app that sorts by date shows them in
  that order. A slug that has a date keeps it. A post added later takes the moment of the
  run that first sees it, and never one before a date already given.

  A file is offered only when publish/build/media.edn names it and it lies in the public
  folder, so the stage is right before the videos exist and is run again when they do. A
  video goes into the sitemap once it has its poster, since a sitemap asks for both. When
  the bytes of an MP3 are not the bytes media.edn has, the run stops, since the length told
  beside it would then be the length of another file.

  While the edition has no :base-url there is no address a feed could name, so the stage
  draws the cover alone.

  Nothing here depends on the clock once every post has its date, so a second run writes
  the same bytes. The cover is drawn again only when its card changed or its file did.

  The podcast feed names no email address.

  The contract is publish/Contract.smile and the prompt of this feature is
  publish/prompts/07 Feeds And Discovery.smile."
  (:require [babashka.fs :as fs]
            [cheshire.core :as json]
            [clojure.string :as str]
            [guide.common :as common]
            [guide.pages :as pages])
  (:import [java.time Instant ZoneOffset]
           [java.time.format DateTimeFormatter]
           [java.time.temporal ChronoUnit]))

(defn- stop
  "Ends the run with one sentence."
  [sentence]
  (throw (ex-info sentence {:stop true})))

(def ^:private esc common/escape-html)
(def ^:private att common/escape-attribute)

(defn- lines
  "Pieces of a file joined one to a line. A piece that is nil is left out."
  [& pieces]
  (str/join "\n" (remove nil? (flatten pieces))))

;; ---------------------------------------------------------------------------------------
;; Lengths and dates

(defn whole-seconds
  "A length in whole seconds, the nearest, and at least one."
  [seconds]
  (max 1 (Math/round (double seconds))))

(defn iso-duration
  "A length in seconds as an ISO 8601 duration, to the second: PT44S, PT7M9S, PT1H2M11S."
  [seconds]
  (let [whole (whole-seconds seconds)
        h     (quot whole 3600)
        m     (quot (rem whole 3600) 60)
        s     (rem whole 60)]
    (str "PT" (when (pos? h) (str h "H")) (when (pos? m) (str m "M")) (when (pos? s) (str s "S")))))

(defn rss-date
  "A moment such as 2026-12-24T18:00:00Z the way RSS writes it, Thu, 24 Dec 2026 18:00:00 GMT."
  [moment]
  (.format DateTimeFormatter/RFC_1123_DATE_TIME (.atOffset (Instant/parse moment) ZoneOffset/UTC)))

;; ---------------------------------------------------------------------------------------
;; The dates of first publication

(def ^:dynamic *published-file*
  "Where the dates of first publication live, which is committed. A test binds its own."
  (common/in-root "publish" "published.edn"))

(def first-moment
  "The date the first post takes on the very first run."
  "2026-12-24T17:00:00Z")

(defn published
  "The dates of first publication as they are written, {slug moment}, or an empty map."
  []
  (or (common/read-edn *published-file*) {}))

(defn- minutes-after
  [^Instant moment n]
  (.plus moment (long n) ChronoUnit/MINUTES))

(defn with-dates
  "The dates held, with one added for every slug that has none, one minute apart in the
  order of slugs. With no date held the first is first-moment. After that the first new one
  is now, or a minute after the last date held when that is later."
  [held slugs ^Instant now]
  (let [new-slugs (remove #(contains? held %) slugs)
        start     (if (empty? held)
                    (Instant/parse first-moment)
                    (let [after-last (minutes-after (Instant/parse (last (sort (vals held)))) 1)
                          now        (.truncatedTo now ChronoUnit/SECONDS)]
                      (if (.isAfter now after-last) now after-last)))]
    (into held (map-indexed (fn [i slug] [slug (str (minutes-after start i))])) new-slugs)))

(defn- published-text
  [dates]
  (str ";; The moment each post of the public guide was first public, one for each slug.\n"
       ";; bb guide:feeds writes a date once and never changes it, so every feed keeps its dates.\n"
       "{" (str/join "\n " (for [[slug moment] (sort-by (juxt val key) dates)]
                             (str (pr-str slug) " " (pr-str moment))))
       "}\n"))

(defn give-dates!
  "Adds a date for every slug that has none and returns all of them. The file is written
  only when a date was added."
  [slugs]
  (let [held  (published)
        dates (with-dates held slugs (Instant/now))]
    (when (not= held dates)
      (common/write-text! *published-file* (published-text dates)))
    dates))

;; ---------------------------------------------------------------------------------------
;; What the guide is, in the words the feeds, the cover and the structured data share

(defn series-title
  [site]
  (str (:series site) " | " (:name site)))

(defn series-line
  "One sentence saying what the guide is, with the number of its posts."
  [site total]
  (str (:series site) " is a series of " total " posts on beating the 6:50 world record of the Scorned Wilderness raid in RuneScape Dragonwilds, to read, hear and watch."))

;; ---------------------------------------------------------------------------------------
;; What the files are made from

(defn- on-disk
  "An entry of media.edn, or nil when its file does not lie in the public folder."
  [entry]
  (when (and entry (fs/regular-file? (common/public-path (:path entry))))
    entry))

(defn- judged-mp3
  "The entry of an MP3 that lies in the public folder, once its bytes are those on disk."
  [entry]
  (when-let [{:keys [path bytes] :as entry} (on-disk entry)]
    (let [there (fs/size (common/public-path path))]
      (when (not= bytes there)
        (stop (str path " has " there " bytes and publish/build/media.edn says " bytes ". Run bb guide:speech, which writes both.")))
      entry)))

(defn gather
  "Everything the three XML files are made from. dates are those give-dates! returned and
  voice is the credit line of the narration, or nil. Each post has :address, :moment and,
  for the files that exist, :mp3, :mp4 and :poster."
  [manifest media dates voice]
  (let [site  (:site manifest)
        posts (:posts manifest)
        slugs (set (map :slug posts))]
    {:site  site
     :voice voice
     :title (series-title site)
     :about (series-line site (count posts))
     :posts (vec (for [{:keys [slug] :as post} posts
                       :let [held (get media slug)]]
                   {:number  (inc (:n post))
                    :slug    slug
                    :title   (:title post)
                    :excerpt (:excerpt post)
                    :address (common/page-address site slug)
                    :moment  (get dates slug)
                    :article (pages/article-html post #(common/page-address site %) slugs)
                    :mp3     (judged-mp3 (:mp3 held))
                    :mp4     (on-disk (:mp4 held))
                    :poster  (on-disk (:poster held))}))}))

;; ---------------------------------------------------------------------------------------
;; XML

(defn- element
  "An element with text in it on one line."
  [tag text]
  (str "<" tag ">" (esc text) "</" tag ">"))

(defn- cdata
  "An element whose text is HTML, kept readable. The one mark that would end it early is
  written in two parts, which a reader joins again."
  [tag html]
  (str "<" tag "><![CDATA[" (str/replace html "]]>" "]]]]><![CDATA[>") "]]></" tag ">"))

(defn- channel-opening
  "What both feeds say of themselves, before what each has alone."
  [{:keys [site title posts]} kind description]
  (let [moments (sort (keep :moment posts))]
    [(element "title" title)
     (element "link" (:base-url site))
     (str "<atom:link href=\"" (att (common/address site (common/public-rel kind))) "\" rel=\"self\" type=\"application/rss+xml\"/>")
     (element "description" description)
     (element "language" (str/lower-case (:language site)))
     (when (seq moments) (element "pubDate" (rss-date (last moments))))
     "<image>"
     (element "url" (common/address site (common/public-rel :cover)))
     (element "title" title)
     (element "link" (:base-url site))
     "</image>"]))

(defn- guid
  [address]
  (str "<guid isPermaLink=\"true\">" (esc address) "</guid>"))

(defn feed-xml
  "The article feed."
  [{:keys [site about posts] :as guide}]
  (lines "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
         "<rss version=\"2.0\" xmlns:atom=\"http://www.w3.org/2005/Atom\" xmlns:content=\"http://purl.org/rss/1.0/modules/content/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\">"
         "<channel>"
         (channel-opening guide :feed about)
         (for [{:keys [title address moment excerpt article]} posts]
           ["<item>"
            (element "title" title)
            (element "link" address)
            (guid address)
            (element "pubDate" (rss-date moment))
            (element "dc:creator" (:author site))
            (element "description" excerpt)
            (cdata "content:encoded" article)
            "</item>"])
         "</channel>"
         "</rss>"
         ""))

(defn podcast-xml
  "The podcast feed. The credit of the voice stands in the description of the channel and in
  the notes of every episode, since the narration is offered in both."
  [{:keys [site about posts voice] :as guide}]
  (lines "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
         "<rss version=\"2.0\" xmlns:atom=\"http://www.w3.org/2005/Atom\" xmlns:content=\"http://purl.org/rss/1.0/modules/content/\" xmlns:itunes=\"http://www.itunes.com/dtds/podcast-1.0.dtd\">"
         "<channel>"
         (channel-opening guide :podcast (str/join " " (remove nil? [about voice])))
         (element "itunes:author" (:author site))
         "<itunes:type>serial</itunes:type>"
         "<itunes:category text=\"Leisure\">"
         "<itunes:category text=\"Video Games\"/>"
         "</itunes:category>"
         "<itunes:explicit>false</itunes:explicit>"
         (str "<itunes:image href=\"" (att (common/address site (common/public-rel :cover))) "\"/>")
         (for [{:keys [number title address moment excerpt mp3]} posts
               :when mp3]
           ["<item>"
            (element "title" title)
            (element "link" address)
            (guid address)
            (element "pubDate" (rss-date moment))
            (element "description" excerpt)
            (cdata "content:encoded"
                   (lines (str "<p>" (esc excerpt) "</p>")
                          (str "<p><a href=\"" (att address) "\">Read this post as an article</a></p>")
                          (when voice (str "<p>" (esc voice) "</p>"))))
            (str "<enclosure url=\"" (att (common/address site (:path mp3))) "\" length=\"" (:bytes mp3) "\" type=\"audio/mpeg\"/>")
            (element "itunes:duration" (whole-seconds (:seconds mp3)))
            (element "itunes:episode" number)
            "<itunes:episodeType>full</itunes:episodeType>"
            "<itunes:explicit>false</itunes:explicit>"
            "</item>"])
         "</channel>"
         "</rss>"
         ""))

(defn- shown-video?
  "A video is listed once its poster is there too, since a sitemap asks for both."
  [{:keys [mp4 poster]}]
  (boolean (and mp4 poster)))

(defn sitemap-xml
  "The sitemap, the index first and the posts after it in reading order."
  [{:keys [site posts]}]
  (lines "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
         "<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\" xmlns:video=\"http://www.google.com/schemas/sitemap-video/1.1\">"
         "<url>"
         (element "loc" (:base-url site))
         "</url>"
         (for [{:keys [title address moment excerpt mp4 poster] :as post} posts]
           ["<url>"
            (element "loc" address)
            (when (shown-video? post)
              ["<video:video>"
               (element "video:thumbnail_loc" (common/address site (:path poster)))
               (element "video:title" title)
               (element "video:description" excerpt)
               (element "video:content_loc" (common/address site (:path mp4)))
               (element "video:duration" (whole-seconds (:seconds mp4)))
               (element "video:publication_date" moment)
               "</video:video>"])
            "</url>"])
         "</urlset>"
         ""))

;; ---------------------------------------------------------------------------------------
;; The structured data and the head of a page

(defn- thing
  "A map for JSON-LD whose keys keep the order they are given in. A key whose value is nil
  is left out."
  [& pairs]
  (apply array-map (mapcat (fn [[k v]] (when (some? v) [k v])) (partition 2 pairs))))

(defn- cover-address
  "The full address of the cover, or nil while it is not drawn."
  [site]
  (when (fs/exists? (common/public-path (common/public-rel :cover)))
    (common/address site (common/public-rel :cover))))

(defn- author-of [site] (thing "@type" "Person" "name" (:author site)))
(defn- publisher-of [site] (thing "@type" "Organization" "name" (:name site) "url" (:base-url site)))
(defn- website-id [site] (common/address site "#website"))
(defn- podcast-id [site] (common/address site "#podcast"))

(defn- series-reference
  "The podcast as an episode names it, whole enough to be read on that page alone."
  [site]
  (thing "@type" "PodcastSeries"
         "@id" (podcast-id site)
         "name" (series-title site)
         "url" (:base-url site)
         "webFeed" (common/address site (common/public-rel :podcast))))

(defn- data-of-index
  [{:keys [site posts]}]
  (let [about (series-line site (count posts))]
    [(thing "@type" "WebSite"
            "@id" (website-id site)
            "name" (series-title site)
            "url" (:base-url site)
            "description" about
            "inLanguage" (:language site)
            "author" (author-of site)
            "publisher" (publisher-of site)
            "image" (cover-address site))
     (thing "@type" "PodcastSeries"
            "@id" (podcast-id site)
            "name" (series-title site)
            "url" (:base-url site)
            "webFeed" (common/address site (common/public-rel :podcast))
            "description" about
            "inLanguage" (:language site)
            "author" (author-of site)
            "publisher" (publisher-of site)
            "image" (cover-address site))]))

(defn- data-of-post
  [{:keys [site post number address media image description]} moment]
  (let [{:keys [mp3 mp4 poster]} media
        {:keys [title excerpt words]} post
        file (fn [entry] (when entry (common/address site (:path entry))))]
    (remove nil?
            [(thing "@type" "Article"
                    "@id" (str address "#article")
                    "headline" title
                    "description" description
                    "url" address
                    "mainEntityOfPage" address
                    "datePublished" moment
                    "inLanguage" (:language site)
                    "wordCount" words
                    "position" number
                    "author" (author-of site)
                    "publisher" (publisher-of site)
                    "image" (or image (cover-address site))
                    "isPartOf" (thing "@type" "WebSite" "@id" (website-id site) "name" (series-title site) "url" (:base-url site)))
             (when mp3
               (thing "@type" "PodcastEpisode"
                      "@id" (str address "#episode")
                      "name" title
                      "description" excerpt
                      "url" address
                      "episodeNumber" number
                      "datePublished" moment
                      "duration" (iso-duration (:seconds mp3))
                      "inLanguage" (:language site)
                      "associatedMedia" (thing "@type" "AudioObject"
                                               "contentUrl" (file mp3)
                                               "encodingFormat" "audio/mpeg"
                                               "duration" (iso-duration (:seconds mp3)))
                      "partOfSeries" (series-reference site)))
             (when mp4
               (thing "@type" "VideoObject"
                      "@id" (str address "#video")
                      "name" title
                      "description" excerpt
                      "url" address
                      "thumbnailUrl" (file poster)
                      "contentUrl" (file mp4)
                      "encodingFormat" "video/mp4"
                      "duration" (iso-duration (:seconds mp4))
                      "uploadDate" moment
                      "inLanguage" (:language site)))])))

(defn structured-data
  "The JSON-LD of a page as a map. page is what guide.pages made for its head. A post that
  has no date yet, since bb guide:feeds has not seen it, has none here."
  [page]
  (thing "@context" "https://schema.org"
         "@graph" (vec (if (= :index (:kind page))
                         (data-of-index page)
                         (data-of-post page (get (published) (get-in page [:post :slug])))))))

(defn json-text
  "A map as JSON that may stand inside a script element. Every < is written \\u003c, so no
  word of a title can close the element. It is laid out over lines, so two closing braces
  never stand side by side, which the check of the guide reads as a placeholder left open."
  [value]
  (str/replace (json/generate-string value {:pretty true}) "<" "\\u003c"))

(defn head-lines
  "The lines guide.pages puts into the head of a page: the links to the two feeds and the
  structured data. The links are relative and the structured data names full addresses."
  [page]
  (let [series (get-in page [:site :series])
        link   (fn [kind what]
                 (str "<link rel=\"alternate\" type=\"application/rss+xml\" title=\"" (att (str series ", " what))
                      "\" href=\"" (att (pages/file-address page (common/public-rel kind))) "\">"))]
    [(link :feed "the articles")
     (link :podcast "the podcast")
     "<script type=\"application/ld+json\">"
     (json-text (structured-data page))
     "</script>"]))

;; ---------------------------------------------------------------------------------------
;; The cover

(def cover-side "The width and the height of the cover in pixels." 3000)
(def cover-limit "The bytes the cover stays under." 512000)

(defn cover-card
  "The cover as one HTML page of 1000 by 1000, which the browser draws three times as large.
  Its colours and its type are those of the edition's look, in the scheme brand.edn names."
  [site total]
  (lines "<!doctype html>"
         (str "<html lang=\"" (att (:language site)) "\" data-theme=\"" (att (:scheme (common/read-edn common/brand-edn) "light")) "\">")
         "<head>"
         "<meta charset=\"utf-8\">"
         (str "<title>" (esc (series-title site)) "</title>")
         "<style>"
         (or (common/read-text common/brand-css)
             (stop "publish/brand/brand.css is not there, and the cover takes its colours from it."))
         "html, body { width: 1000px; height: 1000px; overflow: hidden; }"
         "body { position: relative; background: var(--paper); font-family: Georgia, \"Times New Roman\", serif; }"
         "body > * { position: absolute; left: 72px; right: 72px; margin: 0; white-space: nowrap; }"
         ".name { top: 78px; font-weight: 700; font-size: 122px; line-height: 1; letter-spacing: -0.01em; }"
         ".mark { top: 236px; height: 14px; background: var(--accent); }"
         ".beat { top: 306px; font-weight: 700; font-size: 150px; line-height: 1; letter-spacing: -0.01em; }"
         ".time { top: 424px; left: 58px; font-weight: 700; font-size: 390px; line-height: 1; letter-spacing: -0.02em; color: var(--mark); }"
         ".line { top: 806px; white-space: normal; font: 42px/1.3 system-ui, -apple-system, \"Segoe UI\", Roboto, \"Liberation Sans\", sans-serif; }"
         "</style>"
         "</head>"
         "<body>"
         (str "<p class=\"name\">" (esc (:name site)) "</p>")
         "<div class=\"mark\"></div>"
         (let [[_ before time] (re-matches #"(.*?)\s*(\d+:\d\d)" (:series site))]
           (if time
             [(str "<p class=\"beat\">" (esc before) "</p>")
              (str "<p class=\"time\">" (esc time) "</p>")]
             (str "<p class=\"beat\">" (esc (:series site)) "</p>")))
         (str "<p class=\"line\">" total " posts on beating the world record of the Scorned Wilderness raid in RuneScape Dragonwilds, to read, hear and watch.</p>")
         "</body>"
         "</html>"
         ""))

(defn image-size
  "The width and the height of a picture as ffprobe reads them, [3000 3000], or nil."
  [file]
  (let [{:keys [exit out]} (common/run-command ["ffprobe" "-v" "error" "-select_streams" "v:0"
                                                "-show_entries" "stream=width,height" "-of" "csv=p=0:s=x" file])]
    (when (zero? exit)
      (some->> (re-find #"(\d+)x(\d+)" out) rest (mapv parse-long)))))

(defn- draw-card!
  "Draws the card as a PNG of cover-side by cover-side, with a browser profile of its own, so
  a browser another stage has open is left alone."
  [card png folder]
  (let [profile (str (fs/path folder "profile"))
        side    (quot cover-side 3)
        answer  (common/run-command [(common/browser) "--headless=new" "--no-sandbox" "--hide-scrollbars" "--disable-gpu"
                                     "--force-device-scale-factor=3" (str "--user-data-dir=" profile)
                                     (str "--window-size=" side "," side) (str "--screenshot=" png)
                                     (str (.toUri (fs/path card)))]
                                    {:timeout 120000})]
    (when-not (= [cover-side cover-side] (when (fs/exists? png) (image-size png)))
      (stop (str "The browser " (common/browser) " did not draw the cover at " cover-side " by " cover-side
                 " pixels, exit " (:exit answer) ". " (last (str/split-lines (str (:err answer)))))))))

(defn- write-jpeg!
  "The PNG as a JPEG under cover-limit bytes, at the finest quality that is under it."
  [png jpg]
  (loop [[quality & coarser] [2 3 4 6 8 11 15]]
    (let [{:keys [exit err]} (common/run-command ["ffmpeg" "-v" "error" "-y" "-i" png "-frames:v" "1" "-map_metadata" "-1"
                                                  "-pix_fmt" "yuvj420p" "-fflags" "+bitexact" "-flags:v" "+bitexact"
                                                  "-q:v" quality jpg])]
      (cond
        (not (zero? exit))              (stop (str "ffmpeg did not write the cover. " (str/trim err)))
        (< (fs/size jpg) cover-limit)   quality
        coarser                         (recur coarser)
        :else                           (stop (str "The cover does not come under " cover-limit " bytes."))))))

(defn- make-cover!
  "Draws the cover, or leaves it alone when its card has the hash of the last run and the
  file still has the bytes that run wrote. Returns true when it was drawn."
  [out card]
  (let [file (str (fs/path out (common/public-rel :cover)))
        read (common/hash-of [card cover-side cover-limit])]
    (if (common/unchanged? :feeds :cover {:read read :wrote (common/file-hash file)})
      false
      (let [parent (common/build-path "cover")
            _      (fs/create-dirs parent)
            folder (str (fs/create-temp-dir {:dir parent :prefix "drawing-"}))
            at     (fn [part] (str (fs/path folder part)))]
        (try
          (common/write-text! (at "cover.html") card)
          (draw-card! (at "cover.html") (at "cover.png") folder)
          (write-jpeg! (at "cover.png") (at "cover.jpg"))
          (fs/create-dirs out)
          (fs/move (at "cover.jpg") file {:replace-existing true})
          (common/remember! :feeds :cover {:read read :wrote (common/file-hash file)})
          true
          (finally (fs/delete-tree folder)))))))

;; ---------------------------------------------------------------------------------------
;; The stage

(defn- write-feeds!
  "Gives every post its date and writes the three XML files, each only when it changed.
  Returns what it did."
  [manifest media voice out]
  (let [slugs (map :slug (:posts manifest))
        held  (published)
        dates (give-dates! slugs)
        guide (gather manifest media dates voice)
        write (fn [kind text] (common/write-text! (str (fs/path out (common/public-rel kind))) text))
        wrote {:feed    (write :feed (feed-xml guide))
               :podcast (write :podcast (podcast-xml guide))
               :sitemap (write :sitemap (sitemap-xml guide))}
        posts (:posts guide)]
    {:wrote     wrote
     :bytes     (into {} (map (fn [kind] [kind (fs/size (fs/path out (common/public-rel kind)))])) (keys wrote))
     :articles  (count posts)
     :episodes  (count (filter :mp3 posts))
     :seconds   (reduce + 0 (keep (comp :seconds :mp3) posts))
     :places    (inc (count posts))
     :videos    (count (filter shown-video? posts))
     :dates     (count dates)
     :new-dates (- (count dates) (count held))
     :no-file   (vec (for [slug slugs
                           kind [:mp3 :mp4 :poster]
                           :let [entry (get-in media [slug kind])]
                           :when (and entry (not (on-disk entry)))]
                       (:path entry)))
     :no-page   (vec (remove #(fs/exists? (common/public-path (common/public-rel :page %))) slugs))}))

(defn make!
  "The stage. Draws the cover and, where the edition has an address, gives every post its date
  and writes the three XML files, each only when it changed. Returns what it did. For a test
  opts may have :manifest, :media and :voice in place of what the files have, and :out, a
  folder to write to while the media is still read in the public folder."
  ([] (make! {}))
  ([opts]
   (let [manifest (or (:manifest opts)
                      (try (common/manifest)
                           (catch clojure.lang.ExceptionInfo e (stop (ex-message e)))))
         media    (or (:media opts) (common/media))
         voice    (if (contains? opts :voice) (:voice opts) (pages/voice-credit))
         out      (str (or (:out opts) common/*public-dir*))
         did      (when (:base-url (:site manifest)) (write-feeds! manifest media voice out))
         drawn    (make-cover! out (cover-card (:site manifest) (count (:posts manifest))))]
     (-> (assoc did :out out)
         (assoc-in [:wrote :cover] drawn)
         (assoc-in [:bytes :cover] (fs/size (fs/path out (common/public-rel :cover))))))))

(defn- report
  [{:keys [wrote bytes articles episodes seconds places videos dates new-dates no-file no-page]}]
  (let [did (fn [kind] (str (get bytes kind) " bytes, " (if (get wrote kind) "written" "unchanged")))]
    (println (str "cover.jpg " cover-side " by " cover-side " pixels, " (did :cover)))
    (if-not (:feed bytes)
      (println "The edition has no :base-url, so feed.xml, podcast.xml and sitemap.xml wait for the address of the site.")
      (do (println (str "feed.xml items " articles ", " (did :feed)))
          (println (str "podcast.xml items " episodes
                        (when (pos? episodes) (str ", " (pages/hours-and-minutes seconds)))
                        ", " (did :podcast)))
          (println (str "sitemap.xml entries " places ", with a video " videos ", " (did :sitemap)))
          (println (str "published.edn dates " dates ", new " new-dates))))
    (when (seq no-file)
      (println (str "named in media.edn and not in the public folder, so left out: " (str/join ", " no-file))))
    (when (seq no-page)
      (println (str "pages not written yet " (count no-page) ". Run bb guide:pages.")))))

(defn -main
  "bb guide:feeds."
  [& _]
  (try
    (report (make!))
    (catch clojure.lang.ExceptionInfo e
      (if (:stop (ex-data e))
        (do (binding [*out* *err*] (println (ex-message e)))
            (System/exit 1))
        (throw e)))))
