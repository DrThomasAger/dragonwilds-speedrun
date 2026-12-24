(ns guide.pages
  "Feature 6 of the public guide, the Article Pages.

  Writes the public pages of the guide: index.html, SLUG/index.html for each post of the
  manifest, and brand.css, a copy of publish/brand/brand.css. guide.css is written by hand,
  lies in v1ct0r10u5 beside the pages and adds what the brand file lacks.

  A page is made of the pieces the V1CT0R10U5 site is made of: page-header, lede, card,
  button and footer. A post's page has the way back to the index, the title, the excerpt,
  a section named Listen and a section named Watch for the files publish/build/media.edn
  names, the article, the transcript, the previous and the next post, and a footer. Before
  any audio or video exists a page has the article alone, and the stage is run again when
  the files are there.

  The article is the HTML of the manifest's blocks. A link written /slug/ becomes the way
  to that post's page, a table is set in a box that scrolls sideways alone, and a heading
  takes the id of its block. The blocks marked :nav and :waiting stay out. No word changes.

  Inside the public folder every address is relative and names its file, SLUG/index.html,
  so the folder works from any address, also from a server that answers only for files and
  from a drive. Full addresses come from :base-url and stand in the canonical link and in
  the og and twitter tags.

  Two options follow bb guide:pages. --out FOLDER writes the pages and the two style files
  into another folder. --media-base ADDRESS writes the address of every file that stays in
  the guide's own folder, the audio, the video, the poster, the captions and the two feeds,
  as that full address and the file's place after it, for a copy of the pages on another
  site.

  A page is written again when anything it is made from has changed: this file,
  guide.common, its post, its neighbours, its media, its transcript, the voice, the options
  and its head. A page whose bytes on disk are no longer the bytes this stage wrote is
  written again too. The page of a post the manifest no longer has is taken away. A file
  that lies where a page goes and that this stage never wrote stops the run before
  anything is written, so a folder named by mistake keeps its own first page.

  The transcript is the script of the post, grouped by block, with the start of each
  utterance from the timing. guide.captions gives these groups once it is written, under
  the name transcript; until then they are made here from the two files the contract
  describes, publish/build/script/SLUG.edn and publish/build/timing/SLUG.edn.

  The contract is publish/Contract.smile and the prompt of this feature is
  publish/prompts/06 Article Pages.smile."
  (:require [babashka.fs :as fs]
            [clojure.string :as str]
            [guide.common :as common]))

(defn- stop
  "Ends the run with one sentence."
  [sentence]
  (throw (ex-info sentence {:stop true})))

(def ^:private own-files
  "The two files whose text decides how a page is built."
  [*file* (str (fs/path (fs/parent *file*) "common.clj"))])

(def guide-css
  "guide.css as it is written by hand, in the public folder of the repository."
  (common/in-root "v1ct0r10u5" (common/public-rel :guide-css)))

(def generator
  "What every page says made it. A page that says so and belongs to no post is taken away."
  "bb guide:pages")

;; ---------------------------------------------------------------------------------------
;; Words and numbers

(def ^:private esc common/escape-html)
(def ^:private att common/escape-attribute)

(defn- lines
  "Pieces of a page joined one to a line. A piece that is nil is left out."
  [& pieces]
  (str/join "\n" (remove nil? (flatten pieces))))

(defn- counted
  "A number with its word: 1 minute, 12 minutes."
  [n word]
  (str n " " word (when (not= 1 n) "s")))

(defn length-of
  "A length in seconds as words, to the second: 44 seconds, 12 minutes 14 seconds, 1 hour 2 minutes."
  [seconds]
  (let [whole (Math/round (double seconds))
        h     (quot whole 3600)
        m     (quot (rem whole 3600) 60)
        s     (rem whole 60)]
    (if (zero? whole)
      "0 seconds"
      (str/join " " (remove nil? [(when (pos? h) (counted h "hour"))
                                  (when (pos? m) (counted m "minute"))
                                  (when (pos? s) (counted s "second"))])))))

(defn minutes-of
  "A length in seconds as whole minutes, at least one: 12 minutes."
  [seconds]
  (counted (max 1 (Math/round (/ (double seconds) 60.0))) "minute"))

(defn hours-and-minutes
  "A length in seconds as hours and whole minutes: 3 hours 31 minutes."
  [seconds]
  (let [minutes (max 1 (Math/round (/ (double seconds) 60.0)))
        h       (quot minutes 60)
        m       (rem minutes 60)]
    (str/join " " (remove nil? [(when (pos? h) (counted h "hour"))
                                (when (pos? m) (counted m "minute"))]))))

(defn clock
  "A moment in seconds as a clock reads it, 0:07, 12:14 and 1:02:11."
  [seconds]
  (let [whole (long (Math/floor (double seconds)))
        h     (quot whole 3600)
        m     (quot (rem whole 3600) 60)
        s     (rem whole 60)
        two   (fn [n] (if (< n 10) (str "0" n) (str n)))]
    (if (pos? h)
      (str h ":" (two m) ":" (two s))
      (str m ":" (two s)))))

(defn- seconds-text
  "Seconds as an address and a script read them, to the thousandth and with a point: 0, 7.25, 44."
  [seconds]
  (str/replace (str (/ (Math/round (* 1000.0 (double seconds))) 1000.0)) #"\.0$" ""))

(defn megabytes
  "A number of bytes in megabytes with one decimal: 2.9 MB."
  [bytes]
  (let [tenths (Math/round (/ (double bytes) 104857.6))]
    (str (quot tenths 10) "." (rem tenths 10) " MB")))

;; ---------------------------------------------------------------------------------------
;; What a page reads beside the manifest

(defn theme-colours
  "The colour of the page behind the words, the paper of publish/brand/brand.css, in the
  light and in the dark scheme. A browser tints its own frame with it."
  []
  (let [css   (or (common/read-text common/brand-css)
                  (stop "publish/brand/brand.css is not there, and every page links its copy."))
        paper (fn [selector]
                (some->> (re-find (re-pattern (str "(?s)" selector "\\s*\\{([^}]*)\\}")) css)
                         second
                         (re-find #"--paper:\s*(#[0-9a-fA-F]{3,8})")
                         second))
        light (paper ":root")
        dark  (paper ":root\\[data-theme=\"dark\"\\]")]
    (when-not (and light dark)
      (stop "publish/brand/brand.css names no --paper for :root and for :root[data-theme=\"dark\"], and the theme colour of a page is taken from them."))
    {:light light :dark dark}))

(defn voice-credit
  "The credit line of the voice, from publish/voice.edn, or nil while no voice is chosen. It
  is the value of :credit-line or :credit, or else the first words under a key whose name has
  credit in it. A voice file without one stops the run, since the narration is published
  with its credit."
  []
  (when-let [voice (common/read-edn common/voice-file)]
    (let [words   (fn [v] (when (and (string? v) (not (str/blank? v))) (str/trim v)))
          entries (filter map-entry? (tree-seq coll? seq voice))]
      (or (some #(words (get voice %)) [:credit-line :credit])
          (some (fn [[k v]] (when (and (keyword? k) (str/includes? (name k) "credit")) (words v))) entries)
          (stop "publish/voice.edn has no credit line. The pages read :credit-line, the sentence the site shows under each narration.")))))

(def ^:dynamic *from-captions*
  "The function of guide.captions that gives, for one slug, the utterances of that post with
  their start times grouped by block, when that stage is written and has it under the name
  transcript. A test binds another."
  (delay (try (requiring-resolve 'guide.captions/transcript)
              (catch Throwable _ nil))))

(defn- tidy-groups
  "Groups of utterances with the keys a page reads, or nil when what was given is no vector
  of {:block :utterances [{:id :show :start}]}."
  [groups]
  (when (and (sequential? groups)
             (seq groups)
             (every? (fn [group]
                       (and (map? group)
                            (sequential? (:utterances group))
                            (every? (fn [u] (and (map? u)
                                                 (string? (:show u))
                                                 (or (nil? (:start u)) (number? (:start u)))))
                                    (:utterances group))))
                     groups))
    (vec (for [group groups
               :let  [said (vec (for [u (:utterances group)
                                      :when (not (str/blank? (:show u)))]
                                  (cond-> {:id (:id u) :show (:show u)}
                                    (:start u)                        (assoc :start (:start u))
                                    (or (:kind u) (:kind group))      (assoc :kind (or (:kind u) (:kind group))))))]
               :when (seq said)]
           {:block (:block group) :utterances said}))))

(defn- groups-from-files
  "The transcript of one post from the two files the contract describes, the script and the
  timing. Utterances that follow each other in one block make one group."
  [slug]
  (when-let [script (common/read-edn (common/script-file slug))]
    (let [starts (into {} (map (juxt :id :start)) (:utterances (common/read-edn (common/timing-file slug))))]
      (tidy-groups
       (->> (:utterances script)
            (map (fn [u] (cond-> u (number? (starts (:id u))) (assoc :start (starts (:id u))))))
            (partition-by :block)
            (mapv (fn [group] {:block (:block (first group)) :utterances (vec group)})))))))

(defn transcript
  "The words of one post as its narration reads them, {:from :groups}. :groups is a vector
  of {:block :utterances}, one for each block, and an utterance has :id, :show, :kind and,
  once the post is spoken, :start in seconds. :from is :captions when guide.captions gave
  the groups and :files when they were made here from the script and the timing. It is nil
  for a post that has no script."
  [slug]
  (let [given (when-let [f @*from-captions*]
                (try (tidy-groups (f slug))
                     (catch Throwable _ nil)))]
    (if given
      {:from :captions :groups given}
      (when-let [made (groups-from-files slug)]
        {:from :files :groups made}))))

;; ---------------------------------------------------------------------------------------
;; Addresses as a page writes them

(defn kept-address
  "The address, as a page writes it, of a file that stays in the guide's own public folder:
  audio/SLUG.mp3, video/SLUG.mp4, video/SLUG.vtt, video/SLUG.jpg, feed.xml and podcast.xml.
  It is relative on the guide, and in a copy made with --media-base it is that full address
  with the file's place after it."
  [page rel]
  (if-let [base (:media-base page)]
    (str base rel)
    (str (:root page) rel)))

(defn- page-link
  "The relative address of a post's page, as this page writes it."
  [page slug]
  (str (:root page) (common/public-rel :page slug)))

(defn- index-link
  [page]
  (str (:root page) (common/public-rel :index)))

(defn- lab-link
  "The address of the Raid Lab app, one folder above the guide. A copy on another site
  names it in full, as the folder above the address its media stays at."
  [page]
  (if-let [base (:media-base page)]
    (let [above (str (.resolve (java.net.URI. base) ".."))]
      (if (str/includes? above "..") base above))
    "../index.html"))

;; ---------------------------------------------------------------------------------------
;; The head

(defn head
  "The opening of a page, from <!doctype html> to </head>. This one function builds the head
  of the index and of every post's page.

  page is the map that page-of-index and page-of-post make. What a head reads from it:
    :kind         :index or :post
    :site         the :site of the manifest
    :root         the way from this page to the folder of the guide, \"\" or \"../\"
    :title        the words of <title>
    :headline     the words of og:title
    :description  the description, also of og and twitter
    :address      the page's own full address, from :base-url
    :image        the full address of the picture a link preview shows, or nil
    :theme        the theme colour from the brand, {:light :dark}
    :post         on a post's page, the post of the manifest
    :media        on a post's page what media.edn has for it, on the index all of media.edn
    :posts :pillars  on the index, the posts without their blocks and the pillars
  (kept-address page \"feed.xml\") is the address of a file that stays in the guide's own
  folder, relative here and full in a copy made with --media-base.

  guide.feeds gives the links to the two feeds and the structured data of the page, under
  the name head-lines. It is looked up when a head is built, since guide.feeds itself reads
  this namespace. What this function returns is part of what a page is made from, so a page
  is written again whenever its head changes."
  [page]
  (let [{:keys [kind site root title headline description address image theme]} page
        named    (fn [k v] (str "<meta name=\"" k "\" content=\"" (att v) "\">"))
        property (fn [k v] (str "<meta property=\"" k "\" content=\"" (att v) "\">"))]
    (lines
     "<!doctype html>"
     (str "<html lang=\"" (att (:language site)) "\">")
     "<head>"
     "<meta charset=\"utf-8\">"
     "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
     (str "<title>" (esc title) "</title>")
     (named "description" description)
     (named "author" (:author site))
     (named "generator" generator)
     ;; The brand has no picture for the tab of a browser. Told so, a browser asks for no favicon.ico.
     "<link rel=\"icon\" href=\"data:,\">"
     (str "<link rel=\"canonical\" href=\"" (att address) "\">")
     (str "<meta name=\"theme-color\" media=\"(prefers-color-scheme: light)\" content=\"" (att (:light theme)) "\">")
     (str "<meta name=\"theme-color\" media=\"(prefers-color-scheme: dark)\" content=\"" (att (:dark theme)) "\">")
     (property "og:type" (if (= :post kind) "article" "website"))
     (property "og:site_name" (:name site))
     (property "og:locale" (str/replace (:language site) "-" "_"))
     (property "og:title" headline)
     (property "og:description" description)
     (property "og:url" address)
     (when image (property "og:image" image))
     (named "twitter:card" (if (and image (= :post kind)) "summary_large_image" "summary"))
     (named "twitter:title" headline)
     (named "twitter:description" description)
     (when image (named "twitter:image" image))
     ((requiring-resolve 'guide.feeds/head-lines) page)
     (str "<link rel=\"stylesheet\" href=\"" root (common/public-rel :brand-css) "\">")
     (str "<link rel=\"stylesheet\" href=\"" root (common/public-rel :guide-css) "\">")
     "</head>"
     "")))

;; ---------------------------------------------------------------------------------------
;; The article

(defn- links-made
  "The HTML of a block with every link to a post of the series, written /slug/, turned into
  the address link-of gives for that slug. Every other address stays exactly as it is."
  [html link-of slugs where]
  (let [made (str/replace html #"<a href=\"/([^\"/]+)/\">"
                          (fn [[_ slug]]
                            (when-not (contains? slugs slug)
                              (stop (str where ": a link to /" slug "/, which is no post of the manifest.")))
                            (str "<a href=\"" (att (link-of slug)) "\">")))]
    (when (re-find #"<a href=\"/" made)
      (stop (str where ": a link that starts with / and names no post as /slug/.")))
    made))

(defn- block-html
  [block link-of slugs where]
  (let [html (links-made (:html block) link-of slugs (str where " block " (:id block)))]
    (case (:kind block)
      :heading (str/replace-first html "<h2>" (str "<h2 id=\"" (att (:id block)) "\">"))
      :table   (let [columns (map :text (:header block))]
                 (lines (str "<div class=\"table-box columns-" (min 7 (count columns)) "\" role=\"group\" aria-label=\""
                             (att (str "Table: " (str/join ", " (remove str/blank? columns)))) "\" tabindex=\"0\">")
                        html
                        "</div>"))
      html)))

(defn article-html
  "The article of a post as HTML, made from the blocks of the manifest in their order, the
  blocks marked :nav and :waiting left out. link-of gives the address written for a link to
  another post of the series, from its slug: relative on a page, full in a feed. slugs is
  the set of slugs the series has."
  [post link-of slugs]
  (lines (for [block (:blocks post)
               :when (not (or (:nav block) (:waiting block)))]
           (block-html block link-of slugs (:source post)))))

;; ---------------------------------------------------------------------------------------
;; The pieces of a post's page

(defn- listen-section
  [page]
  (when-let [{:keys [path bytes seconds]} (get-in page [:media :mp3])]
    (let [address (att (kept-address page path))]
      (lines "<section class=\"card player\" id=\"listen\" aria-labelledby=\"listen-title\">"
             "<h2 id=\"listen-title\">Listen</h2>"
             (str "<audio controls preload=\"none\" src=\"" address "\" aria-label=\""
                  (att (str "Narration of " (get-in page [:post :title]))) "\"></audio>")
             (str "<p class=\"player-note\">"
                  (when seconds (str (esc (length-of seconds)) " of narration. "))
                  "<a href=\"" address "\" download>Download the MP3</a>"
                  (when bytes (str " (" (str/replace (megabytes bytes) " " "&nbsp;") ")"))
                  ".</p>")
             "</section>"))))

(defn- watch-section
  [page]
  (when-let [{:keys [path seconds width height]} (get-in page [:media :mp4])]
    (let [poster   (get-in page [:media :poster :path])
          captions (get-in page [:media :vtt :path])]
      (lines "<section class=\"card player\" id=\"watch\" aria-labelledby=\"watch-title\">"
             "<h2 id=\"watch-title\">Watch</h2>"
             (str "<video controls preload=\"none\" playsinline"
                  (when (and captions (:media-base page)) " crossorigin=\"anonymous\"")
                  " src=\"" (att (kept-address page path)) "\""
                  (when poster (str " poster=\"" (att (kept-address page poster)) "\""))
                  " width=\"" (or width 1280) "\" height=\"" (or height 720) "\""
                  " aria-label=\"" (att (str "Read-along video of " (get-in page [:post :title]))) "\">")
             (when captions
               (str "<track kind=\"captions\" src=\"" (att (kept-address page captions)) "\" srclang=\""
                    (att (get-in page [:site :language])) "\" label=\"English captions\">"))
             "</video>"
             (str "<p class=\"player-note\">A read-along video"
                  (when captions " with captions")
                  (when seconds (str ", " (esc (length-of seconds))))
                  ".</p>")
             "</section>"))))

(defn- moved-by-the-transcript
  "The file a time of the transcript opens: the video, or the narration where no video is."
  [page]
  (or (get-in page [:media :mp4 :path]) (get-in page [:media :mp3 :path])))

(defn- transcript-section
  [page]
  (when-let [groups (seq (:transcript page))]
    (let [file   (moved-by-the-transcript page)
          timed? (and file (some :start (mapcat :utterances groups)))
          moment (fn [start]
                   (str "<a href=\"" (att (str (kept-address page file) "#t=" (seconds-text start)))
                        "\" data-t=\"" (seconds-text start) "\" aria-label=\"Play from " (clock start) "\">"
                        (clock start) "</a> "))]
      (lines "<details class=\"card transcript\" id=\"transcript\">"
             "<summary><h2>Transcript</h2></summary>"
             (str "<p class=\"player-note\">The words as the narration reads them."
                  (when timed? " Press a time to play from there.")
                  "</p>")
             (for [{:keys [utterances]} groups]
               (lines "<div class=\"said\">"
                      (for [{:keys [show start kind]} utterances]
                        (str "<p" (when (= "heading" (some-> kind name)) " class=\"said-heading\"") ">"
                             (when (and timed? start) (moment start))
                             (esc show)
                             "</p>"))
                      "</div>"))
             "</details>"))))

(def ^:private seek-script
  "The one script a page may run. A time of the transcript moves the video there, or the
  narration where no video is, and plays it."
  (lines "<script>"
         "document.addEventListener(\"click\", function (event) {"
         "  var line = event.target.closest ? event.target.closest(\"a[data-t]\") : null;"
         "  var player = document.querySelector(\"video\") || document.querySelector(\"audio\");"
         "  if (!line || !player) return;"
         "  event.preventDefault();"
         "  var seconds = Number(line.getAttribute(\"data-t\"));"
         "  var move = function () { player.currentTime = seconds; };"
         "  if (player.readyState > 0) move(); else player.addEventListener(\"loadedmetadata\", move, { once: true });"
         "  var playing = player.play();"
         "  if (playing && playing.catch) playing.catch(function () {});"
         "});"
         "</script>"))

(defn- runs-the-script?
  [page]
  (boolean (and (moved-by-the-transcript page)
                (some :start (mapcat :utterances (:transcript page))))))

(defn- neighbours
  [page]
  (let [{:keys [prev next]} page]
    (when (or prev next)
      (lines "<nav class=\"neighbours\" aria-label=\"Previous and next post\">"
             (when prev
               (str "<a class=\"previous\" rel=\"prev\" href=\"" (att (page-link page (:slug prev))) "\">Previous post, "
                    (esc (:title prev)) "</a>"))
             (when next
               (str "<a class=\"next\" rel=\"next\" href=\"" (att (page-link page (:slug next))) "\">Next post, "
                    (esc (:title next)) "</a>"))
             "</nav>"))))

(defn- footer
  [page]
  (let [{:keys [kind site post voice]} page]
    (lines "<footer>"
           (str "<p>Written by " (esc (:author site)) ".</p>")
           (when voice (str "<p>" (esc voice) "</p>"))
           (if (= :post kind)
             (str "<p><a href=\"" (att (str (:repository site) "/blob/main/" (:source post)))
                  "\">The source of this post on GitHub</a></p>")
             (str "<p><a href=\"" (att (:repository site)) "\">The source of the series on GitHub</a></p>"))
           (when (= :post kind)
             (str "<p><a href=\"" (att (index-link page)) "\">Back to the index</a></p>"))
           "</footer>")))

(defn- post-body
  [page]
  (let [{:keys [site post pillar number total slugs]} page]
    (lines "<body>"
           "<a class=\"skip\" href=\"#article\">Skip to the article</a>"
           "<header class=\"page-header\">"
           (str "<p class=\"way-back\"><a href=\"" (att (index-link page)) "\">Back to the index of " (esc (:series site)) "</a></p>")
           (str "<h1 id=\"title\">" (esc (:title post)) "</h1>")
           (str "<p class=\"lede\">" (esc (:excerpt post)) "</p>")
           (str "<p class=\"post-meta\"><a href=\"" (att (str (index-link page) "#pillar-" (:id pillar))) "\">"
                (esc (:title pillar)) "</a>, post " number " of " total "</p>")
           "</header>"
           "<main>"
           (listen-section page)
           (watch-section page)
           "<article id=\"article\" aria-labelledby=\"title\">"
           (article-html post #(page-link page %) slugs)
           "</article>"
           (transcript-section page)
           (neighbours page)
           "</main>"
           (footer page)
           (when (runs-the-script? page) seek-script)
           "</body>"
           "</html>"
           "")))

;; ---------------------------------------------------------------------------------------
;; The index

(defn- post-card
  [page post]
  (let [heard (get-in page [:media (:slug post) :mp3 :seconds])]
    (lines "<li class=\"card post-card\">"
           (str "<h3><a href=\"" (att (page-link page (:slug post))) "\">" (esc (:title post)) "</a></h3>")
           (str "<p>" (esc (:excerpt post)) "</p>")
           (str "<p class=\"post-meta\">Post " (inc (:n post))
                (when heard (str ", " (minutes-of heard) " of audio"))
                "</p>")
           "</li>")))

(defn- index-body
  [page]
  (let [{:keys [site posts pillars media]} page
        heard   (keep #(get-in media [(:slug %) :mp3 :seconds]) posts)
        watched (keep #(get-in media [(:slug %) :mp4 :seconds]) posts)]
    (lines "<body>"
           "<header class=\"page-header\">"
           (str "<p class=\"kicker\">" (esc (:name site)) "</p>")
           (str "<h1>" (esc (:series site)) "</h1>")
           (str "<p class=\"lede\">The " (esc (:series site)) " series, read, heard and watched: "
                (counted (count posts) "post") " by " (esc (:author site)) ".</p>")
           (str "<p class=\"lede\">" (esc (:description site)) "</p>")
           "</header>"
           "<main>"
           "<section class=\"card\">"
           "<h2>Three ways in</h2>"
           "<ul class=\"ways\">"
           "<li><strong>Read</strong> each post as an article on its own page.</li>"
           (str "<li><strong>Listen</strong> to each post as narration, on its page or in a podcast app."
                (when (seq heard)
                  (str " " (counted (count heard) "narration") ", " (hours-and-minutes (reduce + heard)) " in all."))
                "</li>")
           (str "<li><strong>Watch</strong> each post as a read-along video with captions."
                (when (seq watched)
                  (str " " (counted (count watched) "video") ", " (hours-and-minutes (reduce + watched)) " in all."))
                "</li>")
           "</ul>"
           (str "<p><a class=\"button\" href=\"" (att (page-link page (:hub site))) "\">Start here</a></p>")
           "</section>"
           "<section class=\"card\">"
           "<h2>Feeds</h2>"
           (str "<p>The article feed is <a href=\"" (att (kept-address page (common/public-rel :feed))) "\">"
                (common/public-rel :feed) "</a> and the podcast feed is <a href=\""
                (att (kept-address page (common/public-rel :podcast))) "\">" (common/public-rel :podcast)
                "</a>. Give either address to a feed reader or a podcast app.</p>")
           "</section>"
           (for [pillar pillars
                 :let   [in-pillar (filter #(= (:id pillar) (:pillar %)) posts)]
                 :when  (seq in-pillar)]
             (lines "<section class=\"pillar\">"
                    (str "<h2 id=\"pillar-" (att (:id pillar)) "\">" (esc (:title pillar)) "</h2>")
                    (str "<p class=\"lede\">" (esc (:description pillar)) "</p>")
                    "<ol class=\"posts\" role=\"list\">"
                    (map #(post-card page %) in-pillar)
                    "</ol>"
                    "</section>"))
           "<section class=\"card\">"
           "<h2>The Raid Lab</h2>"
           "<p>Race your runs against the 6:50 and the 7:01 on one clock, loop every skip in this series and track your consistency.</p>"
           (str "<p><a href=\"" (att (lab-link page)) "\">Open the Raid Lab</a></p>")
           "</section>"
           "</main>"
           (footer page)
           "</body>"
           "</html>"
           "")))

;; ---------------------------------------------------------------------------------------
;; A page, from what it is made of to its text

(defn- settled
  "The options with the theme colour and the credit line of the voice read once, so one run
  reads the brand file and the voice file once and every page of it has the same."
  [opts]
  (assoc opts
         :theme (or (:theme opts) (theme-colours))
         :voice (if (contains? opts :voice) (:voice opts) (voice-credit))))

(defn- shared
  "What every page of one run has."
  [manifest opts]
  (let [opts (settled opts)]
    {:site       (:site manifest)
     :media-base (:media-base opts)
     :theme      (:theme opts)
     :voice      (:voice opts)
     :total      (count (:posts manifest))}))

(defn page-of-index
  "Everything the index is made from, as the one map head and the body read."
  [manifest media opts]
  (let [site (:site manifest)]
    (merge (shared manifest opts)
           {:kind        :index
            :root        ""
            :pillars     (:pillars manifest)
            :posts       (mapv #(select-keys % [:n :slug :title :excerpt :pillar :words]) (:posts manifest))
            :media       media
            :title       (str (:series site) ", the Dragonwilds raid speedrunning guide | " (:name site))
            :headline    (str (:series site) ", the Dragonwilds raid speedrunning guide")
            :description (:description site)
            :address     (:base-url site)
            :image       (when (fs/exists? (common/public-path (common/public-rel :cover)))
                           (common/address site (common/public-rel :cover)))})))

(defn page-of-post
  "Everything the page of one post is made from, as the one map head and the body read."
  [manifest media opts post]
  (let [site      (:site manifest)
        slug      (:slug post)
        entry     (get media slug)
        neighbour (fn [slug] (when-let [p (and slug (common/post-of manifest slug))]
                               {:slug slug :title (:title p)}))
        pillar    (or (some #(when (= (:pillar post) (:id %)) %) (:pillars manifest))
                      (stop (str (:source post) ": the pillar " (:pillar post) " is not among the pillars of the manifest.")))
        said      (when (or (:mp3 entry) (:mp4 entry)) (transcript slug))]
    (merge (shared manifest opts)
           {:kind            :post
            :root            "../"
            :post            post
            :number          (inc (:n post))
            :pillar          (select-keys pillar [:id :title])
            :prev            (neighbour (:prev post))
            :next            (neighbour (:next post))
            :slugs           (set (map :slug (:posts manifest)))
            :media           entry
            :transcript      (:groups said)
            :transcript-from (:from said)
            :title           (str (:meta-title post) " | " (:name site))
            :headline        (:title post)
            :description     (:meta-description post)
            :address         (common/page-address site slug)
            :image           (when-let [poster (get-in entry [:poster :path])]
                               (common/address site poster))})))

(defn page-text
  "The whole text of a page, from the map page-of-index or page-of-post made."
  [page]
  (str (head page)
       (if (= :index (:kind page)) (index-body page) (post-body page))))

;; ---------------------------------------------------------------------------------------
;; The stage

(defn- memory
  "The name under which a run remembers what it wrote: pages for the guide's own folder, and
  for another folder pages with a short hash of that folder after it."
  [out]
  (if (= out (str (fs/normalize (fs/absolutize common/*public-dir*))))
    :pages
    (keyword (str "pages-" (subs (common/hash-of out) 0 12)))))

(def ^:private made-here
  "The line by which a page says that this stage made it."
  (str "<meta name=\"generator\" content=\"" generator "\">"))

(defn- place-of
  "Where a page lies in the folder, :rel, and the key it is remembered under, :k."
  [page]
  (if (= :index (:kind page))
    {:rel (common/public-rel :index) :k :index}
    (let [slug (get-in page [:post :slug])]
      {:rel (common/public-rel :page slug) :k slug :slug slug})))

(defn- stop-at-a-page-of-another-hand
  "Ends the run before anything is written when a file lies where a page goes and this stage
  never wrote it: nothing is remembered for it and it does not say bb guide:pages made it.
  A folder named with --out is then the folder of something else, such as the first page of
  another site."
  [out stage pages]
  (doseq [page pages
          :let [{:keys [rel k]} (place-of page)
                file            (str (fs/path out rel))]]
    (when (and (fs/exists? file)
               (common/unchanged? stage k nil)
               (not (str/includes? (str (common/read-text file)) made-here)))
      (stop (str file " is there and bb guide:pages did not write it. The pages of the guide go to a folder of their own.")))))

(defn- write-page!
  "Writes one page, or leaves it alone when what it is made from has the hash of the last
  run and the file still has the bytes that run wrote."
  [out stage code page]
  (let [{:keys [rel k slug]} (place-of page)
        file  (str (fs/path out rel))
        top   (head page)
        read  (common/hash-of [code page top])
        facts {:file rel :slug slug :audio (boolean (get-in page [:media :mp3])) :video (boolean (get-in page [:media :mp4]))
               :transcript (when (seq (:transcript page)) (:transcript-from page))}]
    (if (common/unchanged? stage k {:read read :wrote (common/file-hash file)})
      (assoc facts :did :kept :bytes (fs/size file))
      (let [wrote (common/write-text! file (page-text page))]
        (common/remember! stage k {:read read :wrote (common/file-hash file)})
        (assoc facts :did (if wrote :written :same) :bytes (fs/size file))))))

(defn- write-styles!
  [out]
  (let [brand (or (common/read-text common/brand-css)
                  (stop "publish/brand/brand.css is not there, and every page links its copy."))
        guide (or (common/read-text guide-css)
                  (stop "v1ct0r10u5/guide.css is not there, and every page links it."))]
    {(common/public-rel :brand-css) (common/write-text! (str (fs/path out (common/public-rel :brand-css))) brand)
     (common/public-rel :guide-css) (common/write-text! (str (fs/path out (common/public-rel :guide-css))) guide)}))

(defn- remove-pages-of-posts-that-are-gone!
  "Takes away SLUG/index.html where this stage wrote it and the manifest has no post of that
  slug any more, and the folder when nothing else is in it. Returns the slugs."
  [out slugs]
  (vec (for [folder (sort (map str (fs/list-dir out)))
             :let   [slug (fs/file-name folder)
                     page (fs/path folder "index.html")]
             :when  (and (fs/directory? folder)
                         (not (contains? slugs slug))
                         (fs/regular-file? page)
                         (str/includes? (common/read-text page) made-here))]
         (do (fs/delete page)
             (when (empty? (fs/list-dir folder))
               (fs/delete folder))
             slug))))

(defn make!
  "The stage. Writes the index, the page of each post and the two style files, each only
  when it changed, and returns what it did. opts may have :out, the folder to write to in
  place of the public folder, :media-base, the full address the media stays at, and for a
  test :manifest, :media and :voice in place of what the files have."
  ([] (make! {}))
  ([opts]
   (let [manifest (or (:manifest opts)
                      (try (common/manifest)
                           (catch clojure.lang.ExceptionInfo e (stop (ex-message e)))))
         media    (or (:media opts) (common/media))
         opts     (settled opts)
         out      (str (fs/normalize (fs/absolutize (or (:out opts) common/*public-dir*))))
         stage    (memory out)
         code     (common/hash-of (mapv common/read-text own-files))
         pages    (cons (page-of-index manifest media opts)
                        (map #(page-of-post manifest media opts %) (:posts manifest)))
         _        (stop-at-a-page-of-another-hand out stage pages)
         _        (fs/create-dirs out)
         styles   (write-styles! out)
         done     (mapv #(write-page! out stage code %) pages)]
     {:out     out
      :pages   done
      :styles  styles
      :removed (remove-pages-of-posts-that-are-gone! out (set (map :slug (:posts manifest))))})))

(defn tally
  "The numbers bb guide:pages prints, counted from what make! returned."
  [{:keys [pages]}]
  (let [largest (apply max-key :bytes pages)
        said    (keep :transcript pages)]
    {:pages      (count pages)
     :written    (count (filter #(= :written (:did %)) pages))
     :unchanged  (count (remove #(= :written (:did %)) pages))
     :largest    (select-keys largest [:file :bytes])
     :bytes      (reduce + (map :bytes pages))
     :audio      (count (filter :audio pages))
     :video      (count (filter :video pages))
     :transcript (count said)
     :from       (set said)}))

(defn- place
  "A folder as a person names it: inside the repository by its place there, else by its name."
  [folder]
  (if (fs/starts-with? folder common/root)
    (str (fs/unixify (fs/relativize common/root folder)))
    (str (fs/file-name folder))))

(defn- report
  [{:keys [out styles removed] :as did}]
  (let [{:keys [pages written unchanged largest bytes audio video transcript from]} (tally did)]
    (println (str "pages " pages ", written " written ", unchanged since the last run " unchanged))
    (println (str "largest page " (:bytes largest) " bytes, " (:file largest) ", and all pages together " bytes " bytes"))
    (println (str "with audio " audio ", with video " video ", with transcript " transcript
                  (cond (= #{:captions} from) ", grouped by guide.captions"
                        (= #{:files} from)    ", grouped here from script and timing"
                        (seq from)            ", grouped by guide.captions and here")))
    (doseq [[file wrote] (sort styles)]
      (println (str file (if wrote " written" " unchanged") ", " (fs/size (fs/path out file)) " bytes")))
    (when (seq removed)
      (println (str "pages of posts that are gone, taken away: " (str/join ", " removed))))
    (println (str "folder " (place out)))))

(defn options
  "The words after bb guide:pages as the options of make!. --out FOLDER and --media-base
  ADDRESS, each also written with = between the two."
  [words]
  (loop [words (seq words), found {}]
    (if-let [word (first words)]
      (let [[_ option value] (re-matches #"--(out|media-base)(?:=(.*))?" word)]
        (cond
          (nil? option)
          (stop (str "bb guide:pages takes --out FOLDER and --media-base ADDRESS, and was given " word "."))

          (some? value)
          (recur (next words) (assoc found (keyword option) value))

          (next words)
          (recur (nnext words) (assoc found (keyword option) (second words)))

          :else
          (stop (str "--" option " has nothing after it."))))
      (let [{:keys [out media-base]} found]
        (when (and (contains? found :out) (str/blank? out))
          (stop "--out names no folder."))
        (when (and (contains? found :media-base) (not (re-matches #"https?://[^\s/]+(/\S*)?" (str media-base))))
          (stop (str "--media-base is " (pr-str media-base) ", which is no full web address such as https://example.org/guide/.")))
        (cond-> {}
          out        (assoc :out (str (fs/normalize (fs/absolutize out))))
          media-base (assoc :media-base (if (str/ends-with? media-base "/") media-base (str media-base "/"))))))))

(defn -main
  "bb guide:pages."
  [& words]
  (try
    (report (make! (options words)))
    (catch clojure.lang.ExceptionInfo e
      (if (:stop (ex-data e))
        (do (binding [*out* *err*] (println (ex-message e)))
            (System/exit 1))
        (throw e)))))
