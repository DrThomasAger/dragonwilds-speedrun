(ns guide.check
  "Feature 8 of the public guide, the Verification Suite.

  Reads every file of the public folder, speedrunning-guide for the Raid Lab, and prints one
  line for each check with its numbers. Under the line of a check that failed stands one line
  for each fault, with the file it is in. It exits with 1 when any check failed, and it writes
  nothing.

  The checks, in the order they are printed:
    files         the page, the MP3, the MP4, the captions and the poster of every post are
                  there, so are the files of the whole guide, and nothing else lies beside them
    lengths       the audio, the video, the captions and the timing of a post end within half
                  a second of each other
    formats       the MP3, the MP4, the captions, the poster and the cover are what the
                  contract asks for
    sizes         no file passes 15 million bytes and all of them stay under 200 million
    feeds         feed.xml, podcast.xml and sitemap.xml are well formed, name every post, and
                  every address of the guide in them leads to a file that is there
    links         every relative address of every page and style file leads to a file, and to
                  the place in it where it names one, every full address of the guide in the
                  head of a page leads to a file, and the index leads to every post
    players       the page of every post offers its own audio, video, captions and poster
    other sites   no page loads anything from another site or runs a script from a file
    placeholders  no page, captions file or feed has two curly braces side by side
    private       no file has an email address, a location on a drive or in a home folder, the
                  word password or the name sangha-vault, the tags inside the audio and the
                  video included
    names         no file has one of the names this site may not have, in its words, its own
                  name or its tags
    tests         bb guide:test passes, with one line for each of its namespaces

  While the edition has no :base-url there are no feeds and no page names a full address of
  the guide, and the checks ask for exactly that.

  A private word is reported by its file, its line and its kind, and is not printed. A name of
  another site is reported by its number in the list, and is not printed either. The list is
  the :never of the edition file and, one name on each line, the file that the environment
  variable GUIDE_NEVER names, so a public repository need not have those names in it.

  --public FOLDER judges a copy of the public folder in place of the folder itself. An address
  that leads out of the copy is followed from the place the folder has in the repository. The
  tests judge the repository, so they are left out for a copy, and --without-tests leaves
  them out for the folder itself.

  The contract is publish/Contract.smile and the prompt of this feature is
  publish/prompts/08 Verification Suite.smile. It runs as bb guide:check. What a browser alone
  can show is in tests/guide.spec.js."
  (:require [babashka.fs :as fs]
            [cheshire.core :as json]
            [clojure.data.xml :as xml]
            [clojure.string :as str]
            [guide.common :as common]))

(def half-a-second
  "The most the ends of the audio, the video, the captions and the timing of a post differ."
  0.5)

(def file-limit "The most bytes one file has." 15000000)
(def folder-limit "The bytes the whole folder stays under." 200000000)
(def poster-limit "The bytes a poster stays under." 80000)
(def cover-limit "The bytes the cover stays under." 512000)

(def bit-rate
  "The bits a second of the audio, in the MP3 and in the MP4."
  32000)

(def ^:private faults-shown
  "The most faults printed under one check. The rest are counted."
  44)

(def ^:private at-once
  "How many files are read at the same time."
  4)

(def ^:private an-hour (* 60 60 1000))

(defn- stop
  "Ends the run with one sentence."
  [& words]
  (throw (ex-info (apply str words) {:stop true})))

(defn- together
  "What f gives for each item, in their order, with a few items read at the same time."
  [f items]
  (vec (mapcat (fn [part] (mapv deref (mapv #(future (f %)) part)))
               (partition-all at-once items))))

(defn- one-line [text]
  (str/trim (str/replace (str text) #"\s+" " ")))

;; ---------------------------------------------------------------------------------------
;; What lies in the public folder

(def ^:private post-kinds [:page :mp3 :mp4 :vtt :poster])
(def ^:private feed-kinds [:feed :podcast :sitemap])

(defn- guide-kinds
  "The files of the whole guide. A site without an address has no feeds."
  [site]
  (concat [:index :cover :brand-css :guide-css :manifest] (when (:base-url site) feed-kinds)))

(defn files-in
  "Every file of a folder as its place in it, with forward slashes."
  [folder]
  (->> (file-seq (fs/file folder))
       (filter fs/regular-file?)
       (map #(str (fs/unixify (fs/relativize folder %))))
       sort
       vec))

(defn- text-file? [rel]
  (boolean (re-find #"\.(?:html|css|xml|json|vtt|txt|svg|js|md)$" rel)))

(defn probe
  "What ffprobe says of a file, {:format :streams}, or {:fault} with a sentence."
  [file]
  (let [{:keys [exit out err]} (common/run-command ["ffprobe" "-v" "error" "-of" "json" "-show_format" "-show_streams" file])]
    (if (zero? exit)
      (json/parse-string out true)
      {:fault (str "ffprobe cannot read it: " (one-line err))})))

(defn outer-atoms
  "The names of the outermost atoms of an MP4 file, in their order."
  [file]
  (with-open [in (java.io.RandomAccessFile. (str file) "r")]
    (let [length (.length in)]
      (loop [at 0, found []]
        (if (> (+ at 8) length)
          found
          (let [_    (.seek in at)
                size (bit-and (long (.readInt in)) 0xffffffff)
                kind (byte-array 4)
                _    (.readFully in kind)
                size (case size 0 (- length at) 1 (.readLong in) size)]
            (if (< size 8)
              found
              (recur (+ at size) (conj found (String. kind "ISO-8859-1"))))))))))

(defn survey
  "Everything the checks judge, read once. :public is the folder, :files its files, :there
  those files as a set, :texts the words of every text file, :probes what ffprobe says of
  every MP3, MP4 and JPEG, :atoms the order inside every MP4 and :timings the timing of
  every post."
  [manifest public]
  (let [files (files-in public)
        at    (fn [rel] (str (fs/path public rel)))
        slugs (map :slug (:posts manifest))
        sound (filter #(re-find #"\.(?:mp3|mp4|jpg)$" %) files)]
    {:public  public
     :site    (:site manifest)
     :slugs   slugs
     :files   files
     :there   (set files)
     :bytes   (into {} (map (juxt identity #(fs/size (at %)))) files)
     :texts   (into {} (map (juxt identity #(common/read-text (at %)))) (filter text-file? files))
     :probes  (zipmap sound (together #(probe (at %)) sound))
     :atoms   (into {} (map (juxt identity #(outer-atoms (at %)))) (filter #(str/ends-with? % ".mp4") files))
     :timings (into {} (map (juxt identity #(common/read-edn (common/timing-file %)))) slugs)}))

(defn- place-of [kind slug] (common/public-rel kind slug))

;; ---------------------------------------------------------------------------------------
;; Files

(defn check-files
  [{:keys [site slugs there files]}]
  (let [of      (fn [kind] (filter #(there (place-of kind %)) slugs))
        shared  (map common/public-rel (guide-kinds site))
        wanted  (into (set shared) (for [slug slugs, kind post-kinds] (place-of kind slug)))
        others  (remove wanted files)
        total   (count slugs)]
    {:name   "files"
     :says   (str "posts " total
                  (str/join (for [[kind word] [[:page "pages"] [:mp3 "MP3 files"] [:mp4 "MP4 files"] [:vtt "captions files"] [:poster "posters"]]]
                              (str ", " word " " (count (of kind)))))
                  ", files of the whole guide " (count (filter there shared)) " of " (count shared)
                  ", other files " (count others))
     :faults (concat (when (zero? total) ["the manifest has no post"])
                     (for [rel (sort (remove there wanted))] (str rel " is not there"))
                     (for [rel others] (str rel " is there and is no file of the guide")))}))

;; ---------------------------------------------------------------------------------------
;; Lengths

(defn- seconds-of
  "The length of an MP3 or an MP4 in seconds, or nil."
  [{:keys [probes]} rel]
  (some-> (get-in probes [rel :format :duration]) parse-double))

(def ^:private cue-times #"(?m)^(\d\d):(\d\d):(\d\d)\.(\d\d\d) --> (\d\d):(\d\d):(\d\d)\.(\d\d\d)\s*$")

(defn cues
  "The cues of a captions file, each [start end] in seconds."
  [text]
  (for [[_ & numbers] (re-seq cue-times (str text))
        :let [[h m s t h2 m2 s2 t2] (map parse-long numbers)
              seconds (fn [h m s t] (+ (* 3600 h) (* 60 m) s (/ t 1000.0)))]]
    [(seconds h m s t) (seconds h2 m2 s2 t2)]))

(defn ends-of
  "Where each file of a post ends, in seconds, {name seconds}. A file that gives none has nil."
  [{:keys [texts timings] :as survey} slug]
  (let [timing (get timings slug)]
    (array-map (place-of :mp3 slug) (seconds-of survey (place-of :mp3 slug))
               (place-of :mp4 slug) (seconds-of survey (place-of :mp4 slug))
               (place-of :vtt slug) (second (last (cues (get texts (place-of :vtt slug)))))
               "the timing"         (:duration timing)
               "the last utterance" (:end (last (:utterances timing))))))

(defn check-lengths
  [{:keys [slugs] :as survey}]
  (let [judged (for [slug slugs
                     :let [ends (ends-of survey slug)
                           gone (keep (fn [[k v]] (when-not v k)) ends)]]
                 (if (seq gone)
                   {:gone (str slug ", which has no length of " (str/join " and " gone))}
                   (let [least  (apply min-key val ends)
                         most   (apply max-key val ends)
                         apart  (- (val most) (val least))]
                     {:apart apart
                      :audio (ends (place-of :mp3 slug))
                      :video (ends (place-of :mp4 slug))
                      :fault (when (> apart half-a-second)
                               (format "%s: %s ends at %.3f seconds and %s at %.3f, %.3f apart"
                                       slug (key least) (double (val least)) (key most) (double (val most)) (double apart)))})))
        measured (filter :apart judged)
        hours    (fn [k] (format "%.2f" (/ (reduce + 0.0 (map k measured)) 3600.0)))]
    {:name   "lengths"
     :says   (str "posts measured " (count measured) " of " (count slugs) ", hours of audio " (hours :audio)
                  ", hours of video " (hours :video)
                  (when (seq measured)
                    (format ", most seconds between the ends of one post %.3f of at most %.1f"
                            (double (apply max (map :apart measured))) half-a-second)))
     :faults (concat (keep :fault judged)
                     (when-let [gone (seq (keep :gone judged))]
                       [(str "posts not measured " (count gone) ": " (str/join "; " gone))]))}))

;; ---------------------------------------------------------------------------------------
;; Formats

(defn- stream-of [told kind]
  (first (filter #(= kind (:codec_type %)) (:streams told))))

(defn- differences
  "A sentence for each value that is another than the wanted one."
  [rel pairs]
  (for [[what wanted found] pairs :when (not= wanted found)]
    (str rel ": " what " is " (pr-str found) " and should be " (pr-str wanted))))

(defn- near-the-bit-rate? [text]
  (let [found (some-> text parse-long)]
    (boolean (and found (< (* 0.9 bit-rate) found (* 1.1 bit-rate))))))

(defn faults-of-format
  "What is wrong with the format of one file, as sentences."
  [{:keys [probes atoms texts bytes]} kind rel]
  (let [told (get probes rel)]
    (if-let [fault (:fault told)]
      [(str rel ": " fault)]
      (case kind
        :mp3    (let [audio (stream-of told "audio")]
                  (differences rel [["the codec" "mp3" (:codec_name audio)]
                                    ["the number of channels" 1 (:channels audio)]
                                    ["the sample rate" "22050" (:sample_rate audio)]
                                    ["the bit rate" (str bit-rate) (:bit_rate audio)]]))
        :mp4    (let [video (stream-of told "video")
                      audio (stream-of told "audio")]
                  (concat
                   (differences rel [["the video codec" "h264" (:codec_name video)]
                                     ["the pixel format" "yuv420p" (:pix_fmt video)]
                                     ["the width" 1280 (:width video)]
                                     ["the height" 720 (:height video)]
                                     ["the audio codec" "aac" (:codec_name audio)]
                                     ["the number of audio channels" 1 (:channels audio)]
                                     ["the first of moov and mdat" "moov" (first (filter #{"moov" "mdat"} (get atoms rel)))]])
                   (when-not (near-the-bit-rate? (:bit_rate audio))
                     [(str rel ": the audio bit rate is " (:bit_rate audio) " and should be near " bit-rate)])))
        :vtt    (let [text  (str (get texts rel))
                      cues  (cues text)
                      lines (count (re-seq #"-->" text))]
                  (concat
                   (when-not (re-find #"^WEBVTT\r?\n" text) [(str rel ": the first line is not WEBVTT")])
                   (when (empty? cues) [(str rel ": there is no cue in it")])
                   (when (not= lines (count cues)) [(str rel ": " (- lines (count cues)) " of its times are not well formed")])
                   (when (some (fn [[from to]] (>= from to)) cues) [(str rel ": a cue ends before it starts")])
                   (when (some (fn [[[_ to] [from _]]] (< from to)) (partition 2 1 cues)) [(str rel ": a cue starts before the one before it ends")])))
        (:poster :cover)
        (let [picture (stream-of told "video")
              side    (if (= :cover kind) [3000 3000] [1280 720])
              limit   (if (= :cover kind) cover-limit poster-limit)]
          (concat
           (differences rel [["the picture format" "mjpeg" (:codec_name picture)]
                             ["the width" (first side) (:width picture)]
                             ["the height" (second side) (:height picture)]])
           (when (>= (get bytes rel) limit)
             [(str rel " has " (get bytes rel) " bytes, where it has fewer than " limit)])))))))

(defn check-formats
  [{:keys [slugs there texts] :as survey}]
  (let [wanted (concat (for [kind [:mp3 :mp4 :vtt :poster], slug slugs] [kind (place-of kind slug)])
                       [[:cover (common/public-rel :cover)]])
        absent (remove (comp there second) wanted)
        judged (for [[kind rel] wanted
                     :when (there rel)]
                 {:kind kind :rel rel :faults (faults-of-format survey kind rel)})
        right  (frequencies (map :kind (filter (comp empty? :faults) judged)))
        said   (fn [kind] (str (get right kind 0) " of " (count slugs)))]
    {:name   "formats"
     :says   (str "MP3, mono, 22050 Hz, 32 kbit/s " (said :mp3)
                  ", H.264 yuv420p 1280 by 720 with AAC mono and moov first " (said :mp4)
                  ", WebVTT " (said :vtt) " with " (reduce + (map #(count (cues (get texts (place-of :vtt %)))) slugs)) " cues"
                  ", posters " (said :poster)
                  ", cover " (get right :cover 0) " of 1")
     :faults (concat (mapcat :faults judged)
                     (when (seq absent)
                       [(str "files not judged, since they are not there, " (count absent) ": " (str/join ", " (map second absent)))]))}))

;; ---------------------------------------------------------------------------------------
;; Sizes

(defn check-sizes
  [{:keys [bytes]}]
  (let [total   (reduce + 0 (vals bytes))
        [rel n] (when (seq bytes) (apply max-key val bytes))]
    {:name   "sizes"
     :says   (str "files " (count bytes) ", bytes together " total " of at most " folder-limit
                  (when rel (str ", largest " rel " with " n " of at most " file-limit)))
     :faults (concat (for [[rel n] (sort-by key bytes) :when (> n file-limit)]
                       (str rel " has " n " bytes, where a file has at most " file-limit))
                     (for [[rel n] (sort-by key bytes) :when (zero? n)]
                       (str rel " is empty"))
                     (when (>= total folder-limit)
                       [(str "the folder has " total " bytes, where it stays under " folder-limit)]))}))

;; ---------------------------------------------------------------------------------------
;; Addresses

(defn- tags-of
  "Every opening tag of a page as [name whole], the words inside a script left out."
  [html]
  (map (fn [[whole tag]] [(str/lower-case tag) whole])
       (re-seq #"<([a-zA-Z][a-zA-Z0-9]*)\b[^>]*>" (str/replace (str html) #"(?s)(<script\b[^>]*>).*?</script>" "$1"))))

(defn- attribute [tag-text k]
  (some-> (re-find (re-pattern (str "\\s" k "=\"([^\"]*)\"")) tag-text) second common/html->text))

(def ^:private address-attributes ["href" "src" "poster" "srcset" "data" "action"])

(defn addresses
  "Every address a page has, as {:tag :rel :address}. :rel is what a link element is for."
  [html]
  (for [[tag whole] (tags-of html)
        k           address-attributes
        :let        [address (attribute whole k)]
        :when       address]
    {:tag tag :rel (attribute whole "rel") :address address}))

(defn- style-addresses
  "Every address a style file has, in url() or after @import."
  [css]
  (map (fn [[_ a b]] (or a b))
       (re-seq #"url\(\s*[\"']?([^\"')]+)[\"']?\s*\)|@import\s+[\"']([^\"']+)[\"']" (str/replace (str css) #"(?s)/\*.*?\*/" ""))))

(defn- full? [address]
  (boolean (re-find #"^(?:[a-zA-Z][a-zA-Z0-9+.-]*:|//)" address)))

(defn- ids-of [html]
  (set (map (comp common/html->text second) (re-seq #"\sid=\"([^\"]*)\"" (str html)))))

(def ^:private home
  "The place the public folder has in the repository, from which an address that leads out of
  it is followed."
  common/*public-dir*)

(defn- step-to
  "A file as its place in the public folder, from the file that names it. It begins with ../
  when it lies outside."
  [from path]
  (let [below (str (or (fs/parent from) ""))]
    (str (fs/unixify (fs/normalize (if (str/blank? below) (fs/path path) (fs/path below path)))))))

(defn follow
  "Where a relative address of a file leads, {:rel} the file, in the public folder or beside
  it, or {:fault} with why it leads nowhere. ids gives the ids of a page by its place."
  [{:keys [there]} ids from address]
  (let [[_ path fragment] (re-matches #"([^#?]*)(?:\?[^#]*)?(?:#(.*))?" address)
        rel     (cond (str/blank? path)           from
                      (str/starts-with? path "/") nil
                      :else                       (step-to from path))
        rel     (cond (nil? rel)                                             nil
                      (and (not (str/blank? path)) (or (str/ends-with? path "/") (#{"" "."} rel)))
                      (str/replace (str (when-not (#{"" "."} rel) (str rel "/")) "index.html") "//" "/")
                      :else                                                  rel)
        outside (and rel (str/starts-with? rel ".."))]
    (cond
      (nil? rel)
      {:fault "starts at the root of the server, where an address of the guide is relative"}

      (if outside
        (not (fs/regular-file? (fs/path home rel)))
        (not (there rel)))
      {:fault "leads to no file"}

      (and (not (str/blank? fragment)) (not (str/includes? fragment "=")) (not outside)
           (str/ends-with? rel ".html") (not (contains? (ids rel) fragment)))
      {:fault (str "names a place that " rel " does not have")}

      :else {:rel rel})))

(defn file-at
  "The place in the public folder of a full address of the guide, and nil for the address of
  something else."
  [base address]
  (when (str/starts-with? address base)
    (let [path (str/replace (subs address (count base)) #"[?#].*$" "")]
      (if (or (= "" path) (str/ends-with? path "/")) (str path "index.html") path))))

;; ---------------------------------------------------------------------------------------
;; Feeds

(defn- nodes [tree]
  (filter map? (tree-seq #(seq (:content %)) :content tree)))

(defn- named [tree tag]
  (filter #(= tag (name (:tag %))) (nodes tree)))

(defn- words-in [node]
  (str/join (filter string? (:content node))))

(def ^:private a-full-address #"https?://\S+")

(defn- faults-of-addresses
  "What is wrong with the addresses of a feed. An element or an attribute that is an address
  alone is one of the guide's own. Inside an article a link may also lead to another site."
  [{:keys [there site]} rel tree]
  (let [base   (:base-url site)
        whole  (distinct (filter #(re-matches a-full-address %)
                                 (mapcat #(cons (str/trim (words-in %)) (map str (vals (:attrs %)))) (nodes tree))))
        linked (distinct (mapcat #(map :address (addresses (words-in %))) (named tree "encoded")))
        absent (fn [address] (when-let [file (file-at base address)]
                               (when-not (there file) (str rel ": " address " leads to no file"))))]
    {:count  (count (filter #(file-at base %) (distinct (concat whole linked))))
     :faults (concat (for [address whole :when (nil? (file-at base address))]
                       (str rel ": " address " is outside the public address " base))
                     (keep absent whole)
                     (keep absent (remove (set whole) linked))
                     (for [address linked :when (not (re-matches a-full-address address))]
                       (str rel ": " (pr-str address) " inside an article is no full address")))}))

(defn- faults-of-numbers
  "What is wrong with how many posts a feed names, and with the bytes it gives for an MP3."
  [{:keys [slugs bytes site]} kind rel tree]
  (let [posts  (count slugs)
        count= (fn [what wanted tag]
                 (let [found (count (named tree tag))]
                   (when (not= wanted found) (str rel ": " what " " found ", where there are " wanted))))]
    (remove nil?
            (case kind
              :feed    [(count= "items" posts "item")]
              :podcast (into [(count= "items" posts "item") (count= "enclosures" posts "enclosure")]
                             (for [node (named tree "enclosure")
                                   :let [{:keys [url length]} (:attrs node)
                                         size (get bytes (file-at (:base-url site) (str url)))]
                                   :when (and size (not= (str size) length))]
                               (str rel ": " url " is said to have " length " bytes and has " size)))
              :sitemap [(count= "addresses" (inc posts) "url") (count= "videos" posts "video")]))))

(defn- check-written-feeds
  [{:keys [texts slugs] :as survey}]
  (let [judged (for [kind feed-kinds
                     :let [rel  (common/public-rel kind)
                           text (get texts rel)
                           tree (when text
                                  (try (let [tree (xml/parse-str text)]
                                         ;; the reader is lazy, so every element is asked for here
                                         (doall (nodes tree))
                                         tree)
                                       (catch Exception e {:fault (one-line (ex-message e))})))]]
                 (cond
                   (nil? text)   {:faults [(str rel " is not judged, since it is not there")]}
                   (:fault tree) {:faults [(str rel " is not well formed: " (:fault tree))]}
                   :else
                   (let [found (faults-of-addresses survey rel tree)]
                     {:well   true
                      :count  (:count found)
                      :said   (case kind
                                :feed    (str rel " items " (count (named tree "item")))
                                :podcast (str rel " items " (count (named tree "enclosure")) " with an MP3")
                                :sitemap (str rel " addresses " (count (named tree "url")) " and videos " (count (named tree "video"))))
                      :faults (concat (faults-of-numbers survey kind rel tree) (:faults found))})))]
    {:name   "feeds"
     :says   (str "well formed " (count (filter :well judged)) " of 3"
                  (str/join (map #(str ", " %) (keep :said judged)))
                  ", posts " (count slugs)
                  ", addresses of the guide in them " (reduce + (keep :count judged)))
     :faults (mapcat :faults judged)}))

(defn check-feeds
  [{:keys [site] :as survey}]
  (if (:base-url site)
    (check-written-feeds survey)
    {:name "feeds" :says "none, since the site has no address yet" :faults []}))

;; ---------------------------------------------------------------------------------------
;; Links

(defn- pages-of [{:keys [texts]}]
  (sort (filter #(str/ends-with? % ".html") (keys texts))))

(defn- own-address
  "The full address a page of the guide has."
  [base rel]
  (str base (str/replace rel #"(^|/)index\.html$" "$1")))

(defn- faults-of-head
  "What is wrong with the full addresses of the guide that a page has in its head, the
  structured data among them, and with the address it gives as its own, which is none while
  the site has no address."
  [{:keys [texts there site]} rel]
  (let [base  (:base-url site)
        html  (get texts rel)
        given (when base (distinct (map common/html->text (re-seq (re-pattern (str (java.util.regex.Pattern/quote base) "[^\"\\s<>\\\\]*")) html))))
        mine  (when base (own-address base rel))
        own   (fn [pattern] (some-> (re-find pattern html) second common/html->text))]
    {:count  (count given)
     :faults (concat
              (for [address given :when (not (there (file-at base address)))]
                (str rel ": " address " leads to no file"))
              (differences rel [["the canonical address" mine (own #"<link rel=\"canonical\" href=\"([^\"]*)\"")]
                                ["og:url" mine (own #"<meta property=\"og:url\" content=\"([^\"]*)\"")]]))}))

(defn check-links
  [{:keys [texts site slugs] :as survey}]
  (let [ids      (memoize (fn [rel] (ids-of (get texts rel))))
        pages    (pages-of survey)
        judge    (fn [rel address] (assoc (follow survey ids rel address) :from rel :address address))
        relative (doall
                  (concat
                   (for [rel pages, {:keys [address]} (addresses (get texts rel)) :when (not (full? address))]
                     (judge rel address))
                   (for [rel (filter #(str/ends-with? % ".css") (keys texts)), address (style-addresses (get texts rel)) :when (not (full? address))]
                     (judge rel address))))
        heads    (mapv #(faults-of-head survey %) pages)
        index    (common/public-rel :index)
        reached  (set (keep #(when (= index (:from %)) (:rel %)) relative))
        base     (:base-url site)
        wanted   (concat (map #(place-of :page %) slugs) (when base (map common/public-rel [:feed :podcast])))]
    {:name   "links"
     :says   (str "pages " (count pages) ", relative addresses that lead to their file " (count (filter :rel relative)) " of " (count relative)
                  ", full addresses of the guide in the heads " (reduce + (map :count heads))
                  ", posts and feeds the index leads to " (count (filter reached wanted)) " of " (count wanted))
     :faults (concat (when (empty? pages) ["there is no page"])
                     (for [rel (remove reached wanted)] (str index " does not lead to " rel))
                     (distinct (for [{:keys [from address fault]} relative :when fault]
                                 (str from ": " (pr-str address) " " fault)))
                     (distinct (for [rel pages, {:keys [tag address]} (addresses (get texts rel))
                                     :when (and base (not= "link" tag) (str/starts-with? address base))]
                                 (str rel ": " (pr-str address) " is written in full, where an address inside the guide is relative")))
                     (mapcat :faults heads))}))

;; ---------------------------------------------------------------------------------------
;; Players

(defn check-players
  "A page that was written before its audio or its video has no player for it, and every
  link of it is still right, so this is looked at by itself."
  [{:keys [texts slugs] :as survey}]
  (let [judged (for [slug slugs
                     :let [rel   (place-of :page slug)
                           html  (get texts rel)
                           led   (fn [tag k] (some (fn [[t whole]] (when (= tag t) (some->> (attribute whole k) (follow survey (constantly #{}) rel) :rel)))
                                                   (tags-of html)))
                           found {:mp3 (led "audio" "src") :mp4 (led "video" "src") :poster (led "video" "poster") :vtt (led "track" "src")}]
                     :when html]
                 {:slug slug
                  :faults (when-let [gone (seq (for [[kind word] [[:mp3 "audio"] [:mp4 "video"] [:vtt "captions"] [:poster "poster"]]
                                                     :when (not= (place-of kind slug) (found kind))]
                                                 word))]
                            [(str rel " does not offer its own " (str/join ", " gone))])})]
    {:name   "players"
     :says   (str "pages that offer their own audio, video, captions and poster " (count (filter (comp empty? :faults) judged)) " of " (count slugs))
     :faults (concat (mapcat :faults judged)
                     (for [slug slugs :when (not (get texts (place-of :page slug)))]
                       (str (place-of :page slug) " is not judged, since it is not there")))}))

;; ---------------------------------------------------------------------------------------
;; Other sites

(defn check-other-sites
  [{:keys [texts] :as survey}]
  (let [pages  (pages-of survey)
        styles (filter #(str/ends-with? % ".css") (keys texts))
        ;; a link of a page is followed when a reader presses it, and these two name an address and load nothing
        loads  (concat (for [rel pages, {:keys [tag address] :as found} (addresses (get texts rel))
                             :when (and (not= "a" tag)
                                        (not (and (= "link" tag) (#{"canonical" "alternate"} (:rel found)))))]
                         [rel address])
                       (for [rel styles, address (style-addresses (get texts rel))] [rel address]))
        runs   (for [rel pages
                     [_ opening words] (re-seq #"(?s)(<script\b[^>]*>)(.*?)</script>" (get texts rel))
                     :when (not= "application/ld+json" (attribute opening "type"))]
                 {:rel rel :src (attribute opening "src") :words words})]
    {:name   "other sites"
     :says   (str "files the pages load " (count (remove #(str/starts-with? (second %) "data:") loads))
                  ", from another site " (count (filter #(re-find #"^(?:https?:)?//" (second %)) loads))
                  ", inline scripts " (count (remove :src runs)) " in " (count pages) " pages")
     :faults (concat (distinct (for [[rel address] loads :when (re-find #"^(?:https?:)?//" address)]
                                 (str rel " loads " address " from another site")))
                     (for [{:keys [rel src]} runs :when src] (str rel " runs the script " src))
                     (for [[rel found] (group-by :rel runs) :when (> (count found) 1)]
                       (str rel " runs " (count found) " scripts, where a page runs at most one"))
                     (for [{:keys [rel words]} runs :when (re-find #"\bcookie\b|localStorage|sessionStorage|https?://|\bfetch\s*\(|XMLHttpRequest|sendBeacon" words)]
                       (str rel " runs a script that keeps something about a reader or asks for an address")))}))

;; ---------------------------------------------------------------------------------------
;; Words that stay out

(defn- line-of
  "The number of the line a place in a text lies on, from 1."
  [text at]
  (inc (count (filter #{\newline} (subs text 0 at)))))

(defn- places
  "Where a pattern is found in a text, as the numbers of the lines."
  [pattern text]
  (let [matcher (re-matcher pattern text)]
    (loop [found []]
      (if (.find matcher)
        (recur (conj found (line-of text (.start matcher))))
        (distinct found)))))

(defn check-placeholders
  [{:keys [texts]}]
  (let [judged (sort (filter #(re-find #"\.(?:html|vtt|xml|json)$" %) (keys texts)))
        found  (for [rel judged, line (places #"\{\{|\}\}" (get texts rel))]
                 (str rel " line " line " has two curly braces side by side"))]
    {:name   "placeholders"
     :says   (str "pages, captions, feeds and lists read " (count judged) ", lines with two curly braces side by side " (count found))
     :faults found}))

(def ^:private private-words
  "What is private, as [kind pattern]."
  [["an email address"           #"(?i)[\p{L}\d][\p{L}\d._%+-]*@[a-z\d](?:[a-z\d-]*[a-z\d])?(?:\.[a-z\d-]+)*\.[a-z]{2,}(?![\p{L}\d])"]
   ["a location on a drive"      #"(?<![\p{L}\d])[A-Za-z]:(?:\\|/(?!/))|(?<![\p{L}\d'])[B-HJ-Z] drive(?!\p{L})|/mnt/[a-z]/"]
   ["a location in a home folder" #"(?i)(?<![\p{L}\d.])/(?:home|users|root)/|\\users\\|file://"]
   ["the word password"          #"(?i)password"]
   ["the name sangha-vault"      #"(?i)sangha[\s_-]?vault"]])

(def ^:private private-in-bytes
  "What can be looked for in the bytes of a sound or a picture without being found by chance."
  [["a location in a home folder" #"(?i)/(?:home|users|root)/|\\users\\"]
   ["the word password"           #"(?i)password"]
   ["the name sangha-vault"       #"(?i)sangha[\s_-]?vault"]])

(defn private-kinds
  "The kinds of private words in a text."
  [text]
  (for [[kind pattern] private-words :when (re-find pattern (str text))] kind))

(defn- tag-text
  "The words of the tags inside an MP3, an MP4 or a JPEG, one to a line."
  [told]
  (str/join "\n" (mapcat (comp vals :tags) (cons (:format told) (:streams told)))))

(defn check-private
  [{:keys [public files texts probes slugs timings]}]
  (let [raw    (remove texts files)
        found  (concat
                (for [rel files, kind (private-kinds rel)] (str "the name of " rel " has " kind))
                (for [rel (sort (keys texts)), [kind pattern] private-words, line (places pattern (get texts rel))]
                  (str rel " line " line " has " kind))
                (for [rel (sort (keys probes)), kind (private-kinds (tag-text (get probes rel)))]
                  (str rel " has " kind " in its tags"))
                (apply concat
                       (together (fn [rel]
                                   (let [words (String. ^bytes (fs/read-all-bytes (fs/path public rel)) "ISO-8859-1")]
                                     (doall (for [[kind pattern] private-in-bytes :when (re-find pattern words)]
                                              (str rel " has " kind " in its bytes")))))
                                 raw)))]
    {:name   "private"
     :says   (str "text files read " (count texts) ", sounds and pictures read " (count raw)
                  ", email addresses, locations on a drive or in a home folder, the word password and the name sangha-vault found " (count (distinct found)))
     :faults (distinct found)}))

(defn never-names
  "The names no file of this site may have, in the order of their numbers: the :never of the
  edition, and then the lines of the file GUIDE_NEVER names."
  ([] (never-names common/edition (System/getenv "GUIDE_NEVER")))
  ([edition file]
   (let [lines (when-not (str/blank? file)
                 (str/split-lines (or (common/read-text file)
                                      (stop "GUIDE_NEVER names " file ", which is not there."))))]
     (vec (distinct (remove str/blank? (map str/trim (concat (:never edition) lines))))))))

(defn- name-pattern
  "A name as a pattern that finds it as whole words, in any capitals, with any space between them."
  [name]
  (re-pattern (str "(?iu)(?<![\\p{L}\\d])"
                   (str/join "[\\s_-]+" (map #(java.util.regex.Pattern/quote %) (str/split name #"\s+")))
                   "(?![\\p{L}\\d])")))

(defn check-names
  ([survey] (check-names survey (never-names)))
  ([{:keys [files texts probes]} names]
   (let [found (distinct
                (for [[n pattern] (map-indexed (fn [i name] [(inc i) (name-pattern name)]) names)
                      where       (concat
                                   (for [rel files :when (re-find pattern rel)] (str "the name of " rel))
                                   (for [rel (sort (keys texts)), line (places pattern (get texts rel))] (str rel " line " line))
                                   (for [rel (sort (keys probes)) :when (re-find pattern (tag-text (get probes rel)))] (str rel " in its tags")))]
                  (str where " has name " n " of those this site may not have")))]
     {:name   "names"
      :says   (str "names this site may not have " (count names) ", places that have one " (count found))
      :faults found})))

;; ---------------------------------------------------------------------------------------
;; The tests

(def ^:private result-line
  #"(?m)^(guide\.\S+|all \d+ test namespaces): (\d+) tests, (\d+) assertions, (\d+) failures, (\d+) errors\s*$")

(defn read-results
  "What bb guide:test printed, as the check of the tests. exit is the code it ended with."
  [exit text]
  (let [lines  (re-seq result-line (str text))
        {all true each false} (group-by #(str/starts-with? (second %) "all ") lines)
        broken (map one-line (re-seq #"(?m)^(?:FAIL|ERROR) in .*$|^The namespace .* did not load: .*$" (str text)))
        plain  (fn [[_ who tests assertions failures errors]]
                 (str (str/replace who #"^guide\." "") " " tests " tests, " assertions " assertions, " failures " failures, " errors " errors"))]
    {:name   "tests"
     :says   (if-let [[_ _ tests assertions failures errors] (first all)]
               (str "namespaces " (count each) ", tests " tests ", assertions " assertions ", failures " failures ", errors " errors)
               "bb guide:test gave no result")
     :lines  (map plain each)
     :faults (concat (map #(str "bb guide:test says " %) (distinct broken))
                     (when (and (empty? broken) (or (not (zero? exit)) (empty? all)))
                       [(str "bb guide:test ended with " exit ": " (one-line (last (remove str/blank? (str/split-lines (str text))))))]))}))

(defn check-tests
  "Runs bb guide:test in a program of its own."
  []
  (let [bb (.orElse (.command (.info (java.lang.ProcessHandle/current))) "bb")
        {:keys [exit out err]} (common/run-command [bb "guide:test"] {:dir common/root :timeout an-hour})]
    (read-results exit (str out "\n" err))))

;; ---------------------------------------------------------------------------------------
;; The run

(defn check-folder
  "Every check of a public folder, in their order, each {:name :says :faults}."
  [manifest public]
  (let [survey (survey manifest public)]
    (mapv (fn [check] (update (check survey) :faults vec))
          [check-files check-lengths check-formats check-sizes check-feeds check-links check-players
           check-other-sites check-placeholders check-private check-names])))

(defn lines-of
  "A check as the lines it prints: its name, whether it passed and its numbers, and under
  them each fault."
  [{:keys [name says faults lines]}]
  (let [shown (take faults-shown faults)
        more  (- (count faults) (count shown))]
    (concat [(str (if (empty? faults) "passed" "failed") " " name ": " says)]
            (map #(str "  " %) lines)
            (map #(str "  fault: " %) shown)
            (when (pos? more) [(str "  and " more " faults more")]))))

(defn options
  "The words after bb guide:check, {:public :tests}."
  [words]
  (loop [words (seq words), found {:tests true}]
    (if-let [word (first words)]
      (let [[_ value] (re-matches #"--public=(.*)" word)]
        (cond
          (= "--without-tests" word)                (recur (next words) (assoc found :tests false))
          value                                     (recur (next words) (assoc found :public value :tests false))
          (and (= "--public" word) (next words))    (recur (nnext words) (assoc found :public (second words) :tests false))
          (= "--public" word)                       (stop "--public has no folder after it.")
          :else                                     (stop "bb guide:check takes --public FOLDER and --without-tests, and was given " word ".")))
      (cond-> found
        (:public found) (update :public #(str (fs/normalize (fs/absolutize %))))))))

(defn run!!
  "Prints every check as soon as it is known and returns true when all of them passed."
  [{:keys [public tests]}]
  (let [folder   (or public common/*public-dir*)
        _        (when-not (fs/directory? folder) (stop "There is no folder " folder " to check."))
        manifest (try (common/manifest)
                      (catch clojure.lang.ExceptionInfo e (stop (ex-message e))))
        tell     (fn [check] (run! println (lines-of check)) (flush) check)
        done     (mapv tell (check-folder manifest folder))
        done     (cond-> done tests (conj (tell (check-tests))))
        failed   (remove (comp empty? :faults) done)]
    (when-not tests
      (println (str "The tests of the repository were not run" (when public ", since a copy was checked") ".")))
    (println (str "checks " (count done) ", passed " (- (count done) (count failed)) ", failed " (count failed)
                  (when (seq failed) (str ": " (str/join ", " (map :name failed))))))
    (flush)
    (empty? failed)))

(defn -main
  "bb guide:check."
  [& words]
  (let [passed (try
                 (run!! (options words))
                 (catch Exception e
                   (let [causes (take-while some? (iterate ex-cause e))
                         gone   (some #(when (instance? java.nio.file.NoSuchFileException %) (ex-message %)) causes)
                         said   (cond (some (comp :stop ex-data) causes) (ex-message (first (filter (comp :stop ex-data) causes)))
                                      gone (str "The file " gone " went away while the folder was read. Another stage is writing it, so run the check when that stage has ended."))]
                     (when-not said (throw e))
                     (binding [*out* *err*] (println said))
                     false)))]
    (System/exit (if passed 0 1))))
