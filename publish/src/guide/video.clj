(ns guide.video
  "Feature 5 of the public guide, the Read-Along Video.

  Makes one video for each post, in which the words being read are on screen while the
  narration plays, and writes
    speedrunning-guide/video/SLUG.mp4   the video of the post
    speedrunning-guide/video/SLUG.jpg   its poster, which is the title slide
    publish/build/media.edn     the :mp4 entry of the post, {:path :bytes :seconds :width
                                :height}, and its :poster entry, {:path}

  One utterance of publish/build/script/SLUG.edn gives one slide, a page of 1280 by 720 in
  publish/build/slides/SLUG, drawn in the colours and the two type families of
  publish/brand/brand.edn. Every slide has the name of the site, the series and the title of
  the post small at the top, its place among the slides of the post, and one accent line
  at the bottom that grows from the first slide to the last. Mark marks one thing at most.
    the opening    the title of the post, the series and the author
    a heading      its words, large, in the display family
    a paragraph    its words, between 40 and 64 pixels
    a list         the item being read, sized like a paragraph
    a quotation    its words, and above them who said it, where the script names a speaker
    a table        the whole table with the row being read marked. Where the table is too
                   dense for large letters, the marked row is larger than the others
    the closing    the title of the next post and the name of the site
  A small script in each page finds the largest size at which its words fit, and says in the
  page whether they do. The run stops when the words of a slide do not fit.

  The slides are drawn by the browser guide.common names, Chromium or the one of
  GUIDE_BROWSER. It is started once and spoken to over its debugging port, a few tabs at a
  time, which gives the same picture as --screenshot in a tenth of the time. A picture is
  named by its utterance and the hash of its page, so a page that did not change is not
  drawn again.

  ffmpeg makes the video from the pictures and the MP3 of the post: H.264, yuv420p, 5
  frames a second, a key frame at least every 30 seconds, tuned for still images, with AAC,
  mono, 32 kbit/s, and the moov atom at the front. A slide is shown from the frame that
  holds the :start of its utterance. A frame is a fifth of a second and the silence between
  two utterances is longer, so while words are spoken their own slide is always the one on
  screen.

  A post whose pages, times, audio and tags have the hash of the last run, and whose files
  are there, is left alone. The video, the poster and the slides of a post that is gone are
  taken away.

  The contract is publish/Contract.smile and the prompt of this feature is
  publish/prompts/05 Read-Along Video.smile. It runs as bb guide:video, or as bb guide:video
  SLUG for the posts that are named."
  (:require [babashka.fs :as fs]
            [babashka.http-client :as http]
            [babashka.http-client.websocket :as ws]
            [babashka.process :as process]
            [cheshire.core :as json]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [guide.common :as common]))

(def width 1280)
(def height 720)

(def frames-a-second 5)

(def key-seconds
  "The most seconds between two key frames. x264 also sets one at most new slides, and no slide
  is shown for 30 seconds, so a player that jumps lands near a key frame. With one every 10
  seconds the 34 videos would pass the 110 megabytes they have together."
  30)

(def quality
  "The constant rate factor of x264, where a smaller number is a sharper picture. x264 gives a
  picture that stands still for many frames far more bits than this number says alone, so
  the letters stay crisp: over a whole post the pictures measure about 43 dB PSNR."
  37)

(def audio-bit-rate 32000)

(def smallest-words
  "The least height, in pixels, of the letters of a paragraph, a list item or a quotation."
  40)

(def poster-limit
  "The most bytes a poster has."
  80000)

(def tabs-at-a-time
  "How many slides are drawn at once."
  4)

(def posts-at-a-time
  "How many videos are encoded at once."
  3)

(def ^:private own-file
  "This file. A change in it encodes every video again, from the pictures already drawn."
  *file*)

(def ^:private a-minute (* 60 1000))
(def ^:private half-hour (* 30 a-minute))

(defn- stop
  "Ends the run with one sentence."
  [& words]
  (throw (ex-info (apply str words) {:stop true})))

(def ^:private line-gate (Object.))

(defn- tell
  "Prints one line at once, so the lines of posts that are made together stay whole."
  [& words]
  (locking line-gate
    (println (apply str words))
    (flush)))

(defn- last-words
  "The last lines a command printed, for the sentence of a stop."
  [text]
  (str/join " " (take-last 3 (remove str/blank? (str/split-lines (str text))))))

(defn- put-in-place!
  "Moves a finished file onto its name in one step, so a reader sees a whole file or none."
  [part file]
  (try
    (fs/move part file {:replace-existing true :atomic-move true})
    (catch Exception _
      (fs/move part file {:replace-existing true}))))

(defn- part-of
  "A name beside a file for the file while it is written, one for each process and thread."
  [file]
  (str file ".part-" (.pid (java.lang.ProcessHandle/current)) "-" (.getId (Thread/currentThread))))

(defn- at-a-time
  "Calls f on each item, n of them at once, and returns what it gave in the order of the
  items. After a failure no further item is begun, and the first failure is thrown."
  [n f items]
  (let [items   (vec items)
        taken   (atom -1)
        results (atom {})
        failed  (atom false)
        worker  (fn []
                  (loop []
                    (let [i (swap! taken inc)]
                      (when (and (not @failed) (< i (count items)))
                        (swap! results assoc i (try {:value (f (items i))}
                                                    (catch Throwable e
                                                      (reset! failed true)
                                                      {:error e})))
                        (recur)))))
        workers (doall (repeatedly (min n (count items)) #(future (worker))))]
    (run! deref workers)
    (when-let [failure (some :error (map @results (range (count items))))]
      (throw failure))
    (mapv #(:value (@results %)) (range (count items)))))

;; ---------------------------------------------------------------------------------------
;; The look of a slide

(defn style
  "The style of every slide, from the colours and the type families of the brand file."
  [brand]
  (let [colour (fn [k] (or (get-in brand [:colours k :hex]) (stop "publish/brand/brand.edn names no colour " k ".")))
        family (fn [k] (or (get-in brand [:type k]) (stop "publish/brand/brand.edn names no type family " k ".")))]
    (str ":root { --ink:" (colour :ink) "; --ink-soft:" (colour :ink-soft) "; --paper:" (colour :paper)
         "; --card:" (colour :card) "; --line:" (colour :line) "; --accent:" (colour :accent)
         "; --mark:" (colour :mark) "; --display:" (family :family-display) "; --text:" (family :family-text) "; }\n"
         "* { box-sizing: border-box; margin: 0; padding: 0; }
html, body { width: 1280px; height: 720px; overflow: hidden; }
body { position: relative; background: var(--paper); color: var(--ink); font-family: var(--text); }
header { position: absolute; left: 64px; right: 64px; top: 28px; font-size: 24px; line-height: 32px; color: var(--ink-soft); white-space: nowrap; }
header .name b { color: var(--ink); letter-spacing: 0.08em; margin-right: 16px; }
header .place { position: absolute; right: 0; top: 0; font-variant-numeric: tabular-nums; }
main { position: absolute; left: 64px; right: 64px; top: 112px; height: 540px; display: flex; flex-direction: column; justify-content: center; }
.fit { width: 100%; }
.progress { position: absolute; left: 64px; right: 64px; top: 676px; height: 8px; background: var(--line); }
.progress i { display: block; height: 8px; background: var(--accent); }
.words { line-height: 1.4; overflow-wrap: break-word; text-wrap: pretty; }
.large { font: 700 1em/1.15 var(--display); letter-spacing: -0.01em; text-wrap: balance; }
.lead, .after { font-size: 40px; line-height: 1.35; }
.lead { margin-bottom: 20px; }
.after { margin-top: 32px; color: var(--ink-soft); }
.mark { color: var(--mark); }
.item { padding-left: 1.1em; position: relative; }
.item .dot { position: absolute; left: 0.1em; top: 0.5em; width: 0.4em; height: 0.4em; background: var(--mark); }
.item .number { position: absolute; left: 0; color: var(--mark); font-weight: 700; }
.item.counted { padding-left: 1.6em; }
.item.counted.far { padding-left: 2.2em; }
.quotation { border-left: 8px solid var(--line); padding-left: 40px; }
.who { font-size: 40px; font-weight: 700; margin-bottom: 16px; color: var(--mark); }
table { width: 100%; border-collapse: collapse; line-height: 1.25; color: var(--ink-soft); }
th, td { text-align: left; vertical-align: middle; padding: 0.24em 12px; border-bottom: 1px solid var(--line); }
th { font-weight: 700; border-bottom: 2px solid var(--ink-soft); }
th strong { font-weight: inherit; }
tr > :first-child { padding-left: 24px; }
tr.read { color: var(--ink); background: var(--card); }
tr.read > * { font-size: var(--read, 1em); }
tr.read > :first-child { box-shadow: inset 8px 0 0 var(--mark); }
")))

(def ^:private fitting
  "The script of every page. It sets the largest size at which the words fit their room, and
  writes on the page the size it chose, as data-size, and data-fits. The rows of a table are
  tried one after another as the row being read, so every slide of one table has the same
  letters and the same columns, wide enough for the marked row, whose size is data-read."
  "(() => {
const room = document.querySelector('main'), fit = document.querySelector('.fit'), said = document.documentElement.dataset;
const most = +room.dataset.most, least = +room.dataset.least;
const inside = () => fit.offsetHeight <= room.clientHeight && fit.scrollWidth <= room.clientWidth;
const answer = (size, read, fits) => { said.size = size; said.read = read; said.fits = fits; };
const table = document.querySelector('table');
if (!table) {
  for (let size = most; size >= least; size--) {
    fit.style.fontSize = size + 'px';
    if (inside()) return answer(size, size, true);
  }
  return answer(least, least, false);
}
const rows = [...table.rows], marked = table.querySelector('.read'), heads = [...rows[0].cells];
const whole = row => [...row.cells].every(cell => cell.scrollWidth <= cell.clientWidth);
const tries = [];
for (let size = most; size >= 30; size--) tries.push([size, size]);
for (const read of [30, 28, 26, 24])
  for (let size = read - 1; size >= read / 2 + 2; size--) tries.push([size, read]);
for (let size = 29; size >= least; size--) tries.push([size, size]);
marked.classList.remove('read');
for (const [size, read] of tries) {
  fit.style.fontSize = read + 'px';
  table.style.setProperty('--read', read + 'px');
  table.style.tableLayout = 'auto';
  heads.forEach(head => head.style.width = '');
  const widths = heads.map(head => head.getBoundingClientRect().width);
  heads.forEach((head, i) => head.style.width = widths[i] + 'px');
  table.style.tableLayout = 'fixed';
  fit.style.fontSize = size + 'px';
  if (inside() && rows.every(row => {
    row.classList.add('read');
    const good = inside() && whole(row);
    row.classList.remove('read');
    return good && whole(row);
  })) { marked.classList.add('read'); return answer(size, read, true); }
}
marked.classList.add('read');
answer(least, least, false);
})();")

(def ^:private escape common/escape-html)

(defn- shown
  "Words as a slide shows them. A short word with a hyphen, such as sub-7, stays whole on one
  line, since a line that ends in sub- and goes on with 7 is read as two words. A longer one
  may still break at its hyphen."
  [text]
  (str/replace (escape text) #"[A-Za-z0-9.']+(?:-[A-Za-z0-9.']+)+"
               (fn [word]
                 (if (<= (count word) 14)
                   (str "<span style=\"white-space:nowrap\">" word "</span>")
                   word))))

(defn- around
  "The words before and after a title inside the words of an utterance, with the full stop
  that closes the title taken off, or nil when the title is not in them."
  [show title]
  (when-let [at (and title (str/index-of show title))]
    [(str/trim (subs show 0 at))
     (str/trim (str/replace (subs show (+ at (count title))) #"^\." ""))]))

(defn- titled
  "A slide with a title large in the middle, and the words of the utterance that stand
  before and after it small around it."
  [{:keys [show]} title]
  (if-let [[before after] (around show title)]
    (str (when (seq before) (str "<p class=\"lead mark\">" (shown before) "</p>"))
         "<p class=\"large\">" (shown title) "</p>"
         (when (seq after) (str "<p class=\"after\">" (shown after) "</p>")))
    (stop "The utterance " (pr-str show) " does not hold the title " (pr-str title) ". Run bb guide:script first.")))

(defn- item-words
  "The words of a list item. The number of a numbered list stands in the margin, and so does
  a small mark before the item of any other list. An item that goes on has neither."
  [{:keys [show]} ordered? first?]
  (let [[_ number words] (when (and ordered? first?) (re-matches #"(?s)(\d+\.) (.*)" show))]
    (cond
      number (str "<p class=\"words item counted" (when (> (count number) 2) " far") "\"><span class=\"number\">" number "</span> " (shown words) "</p>")
      first? (str "<p class=\"words item\"><i class=\"dot\"></i>" (shown show) "</p>")
      :else  (str "<p class=\"words item\">" (shown show) "</p>"))))

(defn- cell-words
  "The words of a cell, bold where the post has them bold, since a post can say that bold marks
  the fastest time of a row. Every other mark is left out."
  [{:keys [html]}]
  (str/join (map (fn [[mark tag words]]
                   (cond words            (shown (common/html->text words))
                         (= "strong" tag) mark
                         :else            ""))
                 (re-seq #"</?([a-z]+)[^>]*>|([^<]+)" html))))

(defn- table-words
  "The whole table of a block with one row marked: the row of the utterance, or the names of
  the columns when the utterance names them."
  [block {:keys [row]}]
  (let [line (fn [tag read? cells]
               (str "<tr" (when read? " class=\"read\"") ">"
                    (str/join (map #(str "<" tag ">" (cell-words %) "</" tag ">") cells))
                    "</tr>\n"))]
    (str "<table>\n" (line "th" (nil? row) (:header block))
         (str/join (map-indexed (fn [i cells] (line "td" (= i row) cells)) (:rows block)))
         "</table>")))

(defn slide
  "The page of one utterance, as HTML. deck holds what the slides of a post share, :site,
  :post, :after, the title the closing names, :blocks by :id and :style. place is the number
  of the slide, from 1, and places how many there are. before is the utterance before it."
  [{:keys [site post after blocks style]} place places before {:keys [kind show who] :as utterance}]
  (let [block (get blocks (:block utterance))
        [most least words]
        (case kind
          :opening   [92 44 (titled utterance (:title post))]
          :closing   [80 40 (titled utterance after)]
          :heading   [96 48 (str "<p class=\"large\">" (shown show) "</p>")]
          :paragraph [64 smallest-words (str "<p class=\"words\">" (shown show) "</p>")]
          :list      [64 smallest-words (item-words utterance (:ordered block)
                                                    (not= [(:block utterance) (:item utterance)]
                                                          [(:block before) (:item before)]))]
          :quote     [60 smallest-words (str "<div class=\"quotation\">"
                                             (when who (str "<p class=\"who\">" (escape who) "</p>"))
                                             "<p class=\"words\">" (shown show) "</p></div>")]
          :table     [38 13 (table-words block utterance)]
          (stop "An utterance of kind " (pr-str kind) ", which has no slide yet."))]
    (str "<!DOCTYPE html>\n<html lang=\"" (:language site) "\">\n<head>\n<meta charset=\"utf-8\">\n"
         "<title>" (escape (:title post)) "</title>\n<style>\n" style "</style>\n</head>\n<body class=\"" (name kind) "\">\n"
         "<header><p class=\"name\"><b>" (escape (:name site)) "</b>" (escape (:series site)) "</p>"
         "<p class=\"title\">" (escape (:title post)) "</p>"
         "<p class=\"place\">" place " of " places "</p></header>\n"
         "<main data-most=\"" most "\" data-least=\"" least "\"><div class=\"fit\">" words "</div></main>\n"
         "<div class=\"progress\"><i style=\"width:" (format "%.2f" (/ (* 100.0 place) places)) "%\"></i></div>\n"
         "<script>" fitting "</script>\n</body>\n</html>\n")))

(defn slides
  "The slides of one post in order, each {:id :html :hash}."
  [manifest style post script]
  (let [site  (:site manifest)
        deck  {:site   site
               :post   post
               :after  (:title (common/post-of manifest (or (:next post) (:hub site))))
               :blocks (into {} (map (juxt :id identity)) (:blocks post))
               :style  style}
        spoken (:utterances script)]
    (mapv (fn [place before utterance]
            (let [html (slide deck place (count spoken) before utterance)]
              {:id (:id utterance) :html html :hash (common/hash-of html)}))
          (rest (range)) (cons nil spoken) spoken)))

(defn slide-page
  "Where the page of a slide is kept."
  [slug {:keys [id]}]
  (common/build-path "slides" slug (str id ".html")))

(defn slide-picture
  "Where the picture of a slide is kept. Its name holds the hash of its page."
  [slug {:keys [id hash]}]
  (common/build-path "slides" slug (str id "-" (subs hash 0 16) ".png")))

;; ---------------------------------------------------------------------------------------
;; The browser

(def browser-options
  "How the browser is started. The letters are smoothed in grey, since the colour of the
  smoothing for one kind of screen would be blurred by yuv420p."
  ["--headless=new" "--no-sandbox" "--hide-scrollbars" "--force-device-scale-factor=1" "--disable-lcd-text"
   "--force-color-profile=srgb" "--no-first-run" "--disable-extensions" "--disable-background-networking"
   (str "--window-size=" width "," height)])

(defn- wait-for
  "What f gives, asked again until it gives something or the milliseconds are over."
  [milliseconds f]
  (let [until (+ (System/currentTimeMillis) milliseconds)]
    (loop []
      (or (f)
          (when (< (System/currentTimeMillis) until)
            (Thread/sleep 50)
            (recur))))))

(defn- open-browser!
  "Starts the browser with a debugging port of its own choosing and a profile in the scratch
  folder. Returns {:port :process :home}."
  []
  (let [parent  (str (fs/path (common/scratch-dir) "video"))
        _       (fs/create-dirs parent)
        home    (str (fs/create-temp-dir {:dir parent :prefix "browser-"}))
        log     (io/file home "browser.log")
        profile (str (fs/path home "profile"))
        named   (str (fs/path profile "DevToolsActivePort"))
        running (try
                  (apply process/process {:out :write :out-file log :err :out}
                         (concat [(common/browser)] browser-options
                                 ["--remote-debugging-port=0" (str "--user-data-dir=" profile) "about:blank"]))
                  (catch java.io.IOException e
                    (stop "The browser " (common/browser) " could not be started: " (ex-message e)
                          " Name another with GUIDE_BROWSER.")))
        port    (wait-for a-minute
                          #(some-> (common/read-text named) str/split-lines first parse-long))]
    (when-not port
      (process/destroy-tree running)
      (stop "The browser " (common/browser) " opened no debugging port: " (last-words (common/read-text log))))
    {:port port :process running :home home}))

(defn- close-browser! [{:keys [process home]}]
  (process/destroy-tree process)
  (deref process 10000 nil)
  ;; the last files of a profile can still be open for a moment
  (wait-for 5000 #(try (fs/delete-tree home) true (catch Exception _ nil))))

(defn- ask!
  "Asks a tab one thing over its socket and waits for what it answers."
  [{:keys [socket waiting counted]} method params]
  (let [id     (swap! counted inc)
        answer (promise)]
    (swap! waiting assoc id answer)
    (ws/send! socket (json/generate-string {:id id :method method :params params}))
    (let [told (deref answer a-minute ::silent)]
      (swap! waiting dissoc id)
      (cond
        (= ::silent told) (stop "The browser did not answer " method " within a minute.")
        (:error told)     (throw (ex-info (str "The browser refused " method ": " (:message (:error told))) {:refused true}))
        :else             (:result told)))))

(defn- open-tab!
  "Opens one tab of 1280 by 720 and the socket it is spoken to over."
  [{:keys [port]}]
  (let [told    (json/parse-string (:body (http/put (str "http://127.0.0.1:" port "/json/new?about:blank"))) true)
        waiting (atom {})
        heard   (StringBuilder.)
        socket  (ws/websocket {:uri        (:webSocketDebuggerUrl told)
                               :on-message (fn [_ data last?]
                                             (.append heard (str data))
                                             (when last?
                                               (let [message (json/parse-string (str heard) true)]
                                                 (.setLength heard 0)
                                                 (some-> (get @waiting (:id message)) (deliver message)))))
                               :on-close   (fn [& _]
                                             (doseq [[_ answer] @waiting]
                                               (deliver answer {:error {:message "the socket closed"}})))})
        tab     {:socket socket :waiting waiting :counted (atom 0)}]
    (ask! tab "Emulation.setDeviceMetricsOverride" {:width width :height height :deviceScaleFactor 1 :mobile false})
    tab))

(def ^:private when-loaded
  "Answers once the page is loaded, with its address and what its script said of the fit."
  "new Promise(answer => {
  const tell = () => answer({address: location.href, ...document.documentElement.dataset});
  document.readyState === 'complete' ? tell() : addEventListener('load', tell);
})")

(defn- load-page!
  "Loads a page into a tab. Returns what its script said, {:size :read :fits}, as text."
  [tab page]
  (let [address (str (.toUri (.toAbsolutePath (fs/path page))))
        told    (ask! tab "Page.navigate" {:url address})]
    (when-let [reason (:errorText told)]
      (stop "The browser could not open " page ": " reason))
    (or (wait-for a-minute
                  #(let [told (try (get-in (ask! tab "Runtime.evaluate" {:expression when-loaded :awaitPromise true :returnByValue true})
                                           [:result :value])
                                   (catch clojure.lang.ExceptionInfo e
                                     ;; the page before it went away while it was asked
                                     (when-not (:refused (ex-data e)) (throw e))))]
                     (when (= address (:address told)) told)))
        (stop "The browser did not finish loading " page "."))))

(defn draw!
  "Draws a page as a PNG of 1280 by 720 in a tab, once its script says that its words fit."
  [tab page picture]
  (let [{:keys [size fits] :as told} (load-page! tab page)]
    (when-not (= "true" fits)
      (stop "The words of " page " do not fit on the slide, not even at " size " pixels."))
    (let [data (:data (ask! tab "Page.captureScreenshot" {:format "png"}))
          part (part-of picture)]
      (fs/write-bytes part (.decode (java.util.Base64/getDecoder) ^String data))
      (put-in-place! part (str picture))
      (select-keys told [:size :read]))))

(defn with-tabs
  "Calls f on each item with a tab of one browser, as many at once as there are tabs. f is
  given the tab and the item."
  [f items]
  (when (seq items)
    (let [browser (open-browser!)]
      (try
        (let [tabs (java.util.concurrent.LinkedBlockingQueue.)]
          (dotimes [_ (min tabs-at-a-time (count items))]
            (.put tabs (open-tab! browser)))
          (at-a-time (count tabs)
                     (fn [item]
                       (let [tab (.take tabs)]
                         (try (f tab item)
                              (finally (.put tabs tab)))))
                     items))
        (finally
          (close-browser! browser))))))

;; ---------------------------------------------------------------------------------------
;; The video

(defn schedule
  "How many frames each slide is shown, from the :start of each utterance and the :duration
  of the post. A slide begins at the frame that holds its :start, and the last frame is the
  one the narration ends in."
  [{:keys [duration utterances]}]
  (let [frame  (fn [seconds] (long (Math/floor (+ 1e-6 (* frames-a-second (double seconds))))))
        starts (mapv (comp frame :start) utterances)
        end    (long (Math/ceil (- (* frames-a-second (double duration)) 1e-6)))]
    (mapv - (conj (subvec starts 1) end) (assoc starts 0 0))))

(defn probe
  "What ffprobe says of a video, {:codec :pixels :width :height :rate :frames :audio
  :channels :audio-rate :seconds :video-seconds :audio-seconds}."
  [file]
  (let [answer (common/run-command ["ffprobe" "-v" "error" "-of" "json" "-show_entries"
                                    (str "stream=codec_type,codec_name,pix_fmt,width,height,r_frame_rate,nb_frames,"
                                         "channels,sample_rate,duration:format=duration")
                                    (str file)])
        told   (when (zero? (:exit answer)) (json/parse-string (:out answer) true))
        of     (fn [kind] (first (filter #(= kind (:codec_type %)) (:streams told))))
        video  (of "video")
        audio  (of "audio")
        number (fn [text] (some-> text parse-double))]
    (when-not video
      (stop "ffprobe could not read a video in " file ": " (last-words (:err answer))))
    {:codec         (:codec_name video)
     :pixels        (:pix_fmt video)
     :width         (:width video)
     :height        (:height video)
     :rate          (:r_frame_rate video)
     :frames        (some-> (:nb_frames video) parse-long)
     :audio         (:codec_name audio)
     :channels      (:channels audio)
     :audio-rate    (some-> (:sample_rate audio) parse-long)
     :seconds       (number (:duration (:format told)))
     :video-seconds (number (:duration video))
     :audio-seconds (number (:duration audio))}))

(defn atoms
  "The names of the outermost atoms of an MP4 file, in their order."
  [file]
  (with-open [in (java.io.RandomAccessFile. (io/file (str file)) "r")]
    (let [length (.length in)]
      (loop [at 0, found []]
        (if (> (+ at 8) length)
          found
          (let [_    (.seek in at)
                size (bit-and (long (.readInt in)) 0xffffffff)
                kind (byte-array 4)
                _    (.readFully in kind)
                size (case size 0 (- length at) 1 (.readLong in) size)]
            (when (< size 8)
              (stop file " holds an atom of " size " bytes, which is no MP4."))
            (recur (+ at size) (conj found (String. kind "ISO-8859-1")))))))))

(defn- ffmpeg!
  "Runs ffmpeg with these words, the last of which is the file it writes, and puts the file
  in its place once it is whole."
  [words file]
  (let [part   (part-of file)
        _      (fs/create-dirs (fs/parent file))
        answer (common/run-command (concat ["ffmpeg" "-hide_banner" "-nostdin" "-loglevel" "error" "-y"] words [part])
                                   {:timeout half-hour})]
    (when-not (zero? (:exit answer))
      (fs/delete-if-exists part)
      (stop "ffmpeg could not write " file ": " (last-words (:err answer))))
    (put-in-place! part (str file))))

(def ^:private to-video-colours
  "Turns the colours of a picture into those of a video, and says which they are."
  "scale=out_color_matrix=bt709:out_range=tv:flags=accurate_rnd+full_chroma_int,format=yuv420p")

(defn- encode!
  "Writes the MP4 of a post from its pictures, each with the frames it is shown, and its MP3."
  [pictures frames mp3 mp4 tags]
  (let [quoted (fn [file] (str "'" (str/replace (str file) "'" "'\\''") "'"))
        work   (str (fs/create-temp-file {:dir    (fs/create-dirs (fs/path (common/scratch-dir) "video"))
                                          :prefix "pictures-" :suffix ".txt"}))]
    (try
      ;; the last picture is named twice, since the time of the last line is not counted
      (common/write-text! work (str "ffconcat version 1.0\n"
                                    (str/join (map (fn [picture n]
                                                     (str "file " (quoted picture) "\nduration "
                                                          (format "%.1f" (/ n (double frames-a-second))) "\n"))
                                                   pictures frames))
                                    "file " (quoted (last pictures)) "\n"))
      (ffmpeg! (concat ["-f" "concat" "-safe" "0" "-i" work "-i" mp3
                        "-map" "0:v:0" "-map" "1:a:0"
                        "-vf" (str "fps=" frames-a-second "," to-video-colours)
                        "-frames:v" (reduce + frames)
                        "-c:v" "libx264" "-preset" "slower" "-tune" "stillimage" "-crf" quality
                        ;; grain for the eye is left out, since flat paper and letters have none
                        "-x264-params" "psy-rd=0,0"
                        "-profile:v" "high" "-g" (* key-seconds frames-a-second) "-threads" "2"
                        "-color_primaries" "bt709" "-color_trc" "bt709" "-colorspace" "bt709" "-color_range" "tv"
                        "-c:a" "aac" "-b:a" audio-bit-rate "-ac" "1"
                        "-map_metadata" "-1" "-metadata:s:a:0" "language=eng"]
                       (mapcat (fn [[k v]] ["-metadata" (str (name k) "=" v)]) tags)
                       ["-movflags" "+faststart" "-f" "mp4"])
               mp4)
      (finally
        (fs/delete-if-exists work)))))

(defn- write-poster!
  "Writes a picture as a JPEG under the limit of a poster, at the best quality that keeps to it."
  [picture jpg]
  (loop [q 2]
    (ffmpeg! ["-i" picture "-frames:v" "1" "-vf" "scale=out_range=pc:flags=accurate_rnd+full_chroma_int,format=yuvj420p"
              "-c:v" "mjpeg" "-q:v" q "-update" "1" "-f" "image2"]
             jpg)
    (when (>= (fs/size jpg) poster-limit)
      (if (< q 31)
        (recur (inc q))
        (stop jpg " has " (fs/size jpg) " bytes, where a poster has fewer than " poster-limit ".")))))

(defn- checked
  "What ffprobe says of a video just written, once it is what the contract asks for."
  [mp4 frames duration]
  (let [{:keys [seconds] :as told} (probe mp4)
        order (filter #{"moov" "mdat"} (atoms mp4))]
    (when-not (= {:codec "h264" :pixels "yuv420p" :width width :height height :audio "aac" :channels 1 :frames frames}
                 (select-keys told [:codec :pixels :width :height :audio :channels :frames]))
      (stop mp4 " came out as " (pr-str told) ", where " frames " frames of 1280 by 720 were wanted."))
    (when-not (= "moov" (first order))
      (stop mp4 " has its atoms in the order " (str/join ", " order) ", where moov comes first."))
    (when (> (Math/abs (- seconds (double duration))) 0.5)
      (stop mp4 " lasts " seconds " seconds, where the narration lasts " duration "."))
    told))

(defn megabytes
  "A number of bytes in megabytes of 1024 by 1024 bytes."
  [bytes]
  (/ bytes 1048576.0))

(defn- write-post!
  "Makes the MP4, the poster and the media entries of one post whose pictures are all drawn,
  and remembers the hash of what they were made from."
  [{:keys [n slug slides frames duration mp3 tags hash]}]
  (let [pictures (mapv #(slide-picture slug %) slides)
        mp4      (common/public-path (common/public-rel :mp4 slug))
        jpg      (common/public-path (common/public-rel :poster slug))]
    (encode! pictures frames mp3 mp4 tags)
    (let [{:keys [seconds]} (checked mp4 (reduce + frames) duration)]
      (write-poster! (first pictures) jpg)
      (common/merge-media! slug {:mp4    {:path (common/public-rel :mp4 slug) :bytes (fs/size mp4)
                                          :seconds seconds :width width :height height}
                                 :poster {:path (common/public-rel :poster slug)}})
      (common/remember! :video slug hash)
      (tell "post " (format "%02d" n) " " slug ": wrote " (common/public-rel :mp4 slug) ", " (count slides) " slides, "
            (format "%.1f" (/ seconds 60.0)) " minutes, " (format "%.2f" (megabytes (fs/size mp4))) " MB, poster "
            (quot (fs/size jpg) 1000) " KB"))))

;; ---------------------------------------------------------------------------------------
;; The whole series

(defn- needed
  "What an earlier stage wrote, or a stop that names the stage."
  [value file stage]
  (or value (stop file " is not written yet. Run bb guide:" stage " first.")))

(defn- wanted
  "What the video of one post is made from: its slides, the frames each is shown, its MP3,
  its tags and the hash of all of that with this file."
  [manifest style code voice post]
  (let [slug   (:slug post)
        site   (:site manifest)
        script (needed (common/read-edn (common/script-file slug)) (str "publish/build/script/" slug ".edn") "script")
        timing (needed (common/read-edn (common/timing-file slug)) (str "publish/build/timing/" slug ".edn") "speech")
        mp3    (common/public-path (common/public-rel :mp3 slug))
        sound  (needed (common/file-hash mp3) (str "speedrunning-guide/" (common/public-rel :mp3 slug)) "speech")
        _      (when-not (= (map :id (:utterances script)) (map :id (:utterances timing)))
                 (stop "The timing of " slug " has other utterances than its script. Run bb guide:speech first."))
        slides (slides manifest style post script)
        frames (schedule timing)
        tags   (cond-> (array-map :title (:title post) :artist (:author site) :album (:series site)
                                  :track (str (inc (:n post))))
                 (and (:credit-line voice) (= (:voice voice) (:voice timing))) (assoc :comment (:credit-line voice)))]
    {:n        (:n post)
     :slug     slug
     :slides   slides
     :frames   frames
     :duration (:duration timing)
     :mp3      mp3
     :tags     tags
     :hash     (common/hash-of [code sound (vec tags) (mapv :hash slides) frames])}))

(defn- made?
  "True when the files of a post are there and are the ones the last run remembered."
  [{:keys [slug hash]}]
  (let [mp4 (common/public-path (common/public-rel :mp4 slug))]
    (and (common/unchanged? :video slug hash)
         (fs/exists? mp4)
         (fs/exists? (common/public-path (common/public-rel :poster slug)))
         (= (fs/size mp4) (get-in (common/media) [slug :mp4 :bytes])))))

(defn- write-pages!
  "Writes the pages of the slides of a post, takes away the pages and pictures of slides
  that are gone, and returns the slides that have no picture yet, each with its :slug."
  [{:keys [slug slides]}]
  (let [folder (common/build-path "slides" slug)
        kept   (into #{} (mapcat #(vector (slide-page slug %) (slide-picture slug %))) slides)]
    (fs/create-dirs folder)
    (doseq [slide slides]
      (common/write-text! (slide-page slug slide) (:html slide)))
    (doseq [file (map str (fs/list-dir folder)) :when (not (kept file))]
      (fs/delete-if-exists file))
    (->> slides
         (remove #(fs/exists? (slide-picture slug %)))
         (mapv #(assoc % :slug slug)))))

(defn- take-away-gone!
  "Takes away the video, the poster, the slides and the media entries of every post that is
  gone, and returns how many it found. The captions beside the videos are left to their stage."
  [slugs]
  (let [named (fn [folder pattern]
                (when (fs/exists? folder)
                  (for [file (fs/glob folder pattern)
                        :let [slug (str/replace (fs/file-name file) #"\.(mp4|jpg)$" "")]
                        :when (not (slugs slug))]
                    [slug file])))
        gone  (concat (named (common/public-path "video") "*.{mp4,jpg}")
                      (named (common/build-path "slides") "*"))
        told  (for [[slug entry] (common/media) :when (and (or (:mp4 entry) (:poster entry)) (not (slugs slug)))] slug)]
    (doseq [[_ file] gone]
      (if (fs/directory? file) (fs/delete-tree file) (fs/delete-if-exists file)))
    (doseq [slug told]
      (common/merge-media! slug {:mp4 nil :poster nil}))
    (count (distinct (concat (map first gone) told)))))

(defn tally
  "The numbers bb guide:video prints, counted from media.edn and the files of the posts of a
  manifest: the videos there are, their seconds and their bytes."
  [manifest]
  (let [media (common/media)
        found (for [{:keys [slug]} (:posts manifest)
                    :let [mp4 (common/public-path (common/public-rel :mp4 slug))]
                    :when (fs/exists? mp4)]
                {:bytes (fs/size mp4) :seconds (get-in media [slug :mp4 :seconds] 0.0)})]
    {:files   (count found)
     :seconds (reduce + 0.0 (map :seconds found))
     :bytes   (reduce + 0 (map :bytes found))}))

(defn make!
  "The stage. Draws the slides that have no picture yet, then encodes the video of each post
  whose slides, times, audio or tags changed. With slugs, it makes those posts alone.
  Returns the manifest and what it did."
  [& slugs]
  (let [manifest (common/manifest)
        unknown  (remove #(common/post-of manifest %) slugs)
        _        (when (seq unknown) (stop "No post is named " (str/join ", " unknown) "."))
        chosen   (if (seq slugs) (filter (comp (set slugs) :slug) (:posts manifest)) (:posts manifest))
        style    (style (needed (common/read-edn common/brand-edn) "publish/brand/brand.edn" "manifest"))
        code     (common/hash-of (common/read-text own-file))
        voice    (common/read-edn common/voice-file)
        posts    (at-a-time tabs-at-a-time #(wanted manifest style code voice %) chosen)
        todo     (vec (remove made? posts))
        _        (tell "posts " (count posts) ": " (count todo) " to make, " (- (count posts) (count todo)) " unchanged since the last run")
        blank    (vec (mapcat write-pages! todo))
        drawn    (atom 0)]
    (tell "slides of those posts " (reduce + (map (comp count :slides) todo)) ": " (count blank) " to draw")
    (with-tabs (fn [tab {:keys [slug] :as slide}]
                 (draw! tab (slide-page slug slide) (slide-picture slug slide))
                 (let [n (swap! drawn inc)]
                   (when (zero? (rem n 200)) (tell "drew " n " of " (count blank) " slides"))))
      blank)
    (at-a-time posts-at-a-time write-post! todo)
    {:manifest manifest
     :made     (count todo)
     :kept     (- (count posts) (count todo))
     :gone     (if (seq slugs) 0 (take-away-gone! (set (map :slug (:posts manifest)))))
     :slides   (reduce + (map (comp count :slides) todo))
     :drawn    (count blank)}))

(defn- report
  [{:keys [manifest made kept gone slides drawn]}]
  (let [{:keys [files seconds bytes]} (tally manifest)]
    (println (str "posts made " made ", unchanged since the last run " kept
                  (when (pos? gone) (str ", and the videos of " gone " posts that are gone taken away"))))
    (println (str "slides of the posts made " slides ", drawn in this run " drawn))
    (println (str "videos " files ", hours of video " (format "%.2f" (/ seconds 3600.0))
                  ", megabytes " (format "%.1f" (megabytes bytes))))))

(defn -main
  "bb guide:video, for every post or for the ones named after it."
  [& slugs]
  (try
    (report (apply make! slugs))
    (catch clojure.lang.ExceptionInfo e
      (if (:stop (ex-data e))
        (do (binding [*out* *err*] (println (ex-message e)))
            (System/exit 1))
        (throw e)))
    (finally
      (shutdown-agents))))
