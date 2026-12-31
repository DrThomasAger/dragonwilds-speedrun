(ns guide.manifest
  "Feature 1 of the public guide, the Guide Manifest.

  Reads the posts of content/blog/posts into publish/build/manifest.edn, which every later
  stage reads, and writes speedrunning-guide/manifest.json, the public form without the blocks.

  The front matter is read with clj-yaml. The Markdown is read by the small reader below,
  written for exactly the constructs the posts use. These are the constructs it knows.

  Blocks, each parted from the next by an empty line:
    a heading of level 2, written ## and a space
    a paragraph on one line
    a list of lines that each start with a hyphen and a space
    a numbered list of lines that count 1. 2. 3.
    a table of rows between | marks, with a rule of hyphens under its header
    a quotation on one line that starts with > and a space
    a placeholder between two curly braces, which marks its block :waiting true
    the two comments that open and close the series navigation, which mark the
      paragraphs between them :nav true

  Marks inside a line:
    **bold**, *italic*, ***bold italic***, and one of these inside another
    [words](address), a link, whose address is kept exactly
    `code`
    square brackets that hold plain words, an underscore inside a word, and the
      characters & < > which are written as entities in the HTML

  Anything else stops the run with the file and the line, so nothing is dropped in silence.

  A block holds :id, :kind, :line, :text and :html, a heading :level, a list :ordered and
  :items, a table :header and :rows. An item and a cell are each {:text :html}. :text is the
  plain words with no marks and no addresses. :html uses only the tags h2, p, ul, ol, li,
  table, thead, tbody, tr, th, td, blockquote, strong, em, code and a, the one attribute
  href, and the entities &amp; &lt; &gt; and, inside an address, &quot;.

  A block marked :nav repeats what :prev, :next and the hub of the series already give, in
  the addresses of the Ghost site the posts were written for, so a stage that speaks or
  draws a post leaves those blocks out. :words counts the words a reader is given, every
  block except those marked :nav or :waiting.

  From the front matter the manifest takes title, slug, excerpt, tags, meta_title,
  meta_description, pillar, series_order, prev and next, and the author for the site.
  feature_image_alt, canonical and status belong to the Ghost import and stay there, and the
  posts of an edition of its own need not have them."
  (:require [babashka.fs :as fs]
            [cheshire.core :as json]
            [clj-yaml.core :as yaml]
            [clojure.string :as str]
            [guide.common :as common]))

(def site-name (:name common/edition))
(def series "Beat 6:50")
(def language "en-GB")

(def ^:private reader-files
  "The two files whose text decides how a post is read. A post is read again when it or
  either of these has changed."
  [*file* (str (fs/path (fs/parent *file*) "common.clj"))])

(defn- stop
  "Ends the run with one sentence that names the file and the line."
  [{:keys [file line] :as where} sentence]
  (throw (ex-info (str (when file (str file (when line (str " line " line)) ": ")) sentence)
                  (assoc where :stop true))))

(defn- relative
  "A file as its location inside the repository, with forward slashes. A post is named by the
  file it is in content/blog/posts, also where an edition has a posts folder of its own."
  [file]
  (if (fs/starts-with? (fs/absolutize file) common/posts-dir)
    (str "content/blog/posts/" (fs/file-name file))
    (str (fs/unixify (fs/relativize common/root (fs/absolutize file))))))

;; ---------------------------------------------------------------------------------------
;; The marks inside one line

(defn- space? [c] (or (nil? c) (Character/isWhitespace (char c))))
(defn- word-char? [c] (and (some? c) (Character/isLetterOrDigit (char c))))
(defn- sign? [c] (not (or (space? c) (word-char? c))))

(def ^:private special
  "The characters that can begin a mark. Every other character is a plain word character."
  #{\` \! \[ \] \* \_ \< \\ \& \~})

(declare pieces pair-marks)

(defn- pieces
  "Cuts one line of words into its pieces: plain words, code, links and runs of asterisks.
  A run of asterisks is noted with whether it may open and whether it may close, by the
  characters on each side of it, the way CommonMark decides it."
  [^String s where]
  (let [n  (count s)
        at (fn [i] (when (< -1 i n) (.charAt s (int i))))]
    (loop [i 0, out [], open-brackets 0]
      (if (>= i n)
        (do (when (pos? open-brackets)
              (stop where "a square bracket that is opened and never closed"))
            out)
        (let [c (.charAt s (int i))]
          (cond
            (not (special c))
            (let [j (loop [j (inc i)] (if (and (< j n) (not (special (.charAt s (int j))))) (recur (inc j)) j))]
              (recur j (conj out {:t :text :s (subs s i j)}) open-brackets))

            (= c \`)
            (let [close (str/index-of s "`" (inc i))
                  code  (when close (subs s (inc i) close))]
              (cond
                (= (at (inc i)) \`)    (stop where "code opened with two backticks; the posts use one")
                (nil? close)           (stop where "a backtick that opens code and is never closed")
                (not= code (str/trim code)) (stop where "code that starts or ends with a space")
                :else (recur (inc close) (conj out {:t :code :s code}) open-brackets)))

            (= c \!)
            (if (= (at (inc i)) \[)
              (stop where "an image; the posts hold none")
              (recur (inc i) (conj out {:t :text :s "!"}) open-brackets))

            (= c \[)
            (let [close (str/index-of s "]" (inc i))
                  inner (str/index-of s "[" (inc i))]
              (cond
                (nil? close)
                (stop where "a square bracket that is opened and never closed")

                (and inner (< inner close))
                (stop where "a square bracket inside square brackets")

                (= (at (inc close)) \()
                (let [end     (str/index-of s ")" (+ close 2))
                      address (when end (subs s (+ close 2) end))
                      words   (subs s (inc i) close)]
                  (cond
                    (nil? end)
                    (stop where "a link whose address is never closed")

                    (or (str/blank? address) (re-find #"[\s()<>\"]" address))
                    (stop where "a link whose address is empty or holds a space, a bracket, a quotation mark or a title")

                    (str/blank? words)
                    (stop where "a link with no words")

                    :else
                    (recur (inc end)
                           (conj out {:t :link :href address :nodes (pair-marks (pieces words where) where)})
                           open-brackets)))

                (contains? #{\[ \:} (at (inc close)))
                (stop where "a link that points at a definition elsewhere in the file")

                :else
                (recur (inc i) (conj out {:t :text :s "["}) (inc open-brackets))))

            (= c \])
            (if (pos? open-brackets)
              (recur (inc i) (conj out {:t :text :s "]"}) (dec open-brackets))
              (stop where "a closing square bracket with no opening one"))

            (= c \*)
            (let [j      (loop [j i] (if (and (< j n) (= \* (.charAt s (int j)))) (recur (inc j)) j))
                  length (- j i)
                  before (at (dec i))
                  after  (at j)
                  opens  (and (not (space? after)) (or (not (sign? after)) (space? before) (sign? before)))
                  closes (and (not (space? before)) (or (not (sign? before)) (space? after) (sign? after)))]
              (cond
                (> length 3)
                (stop where "more than three asterisks in a row")

                (not (or opens closes))
                (stop where "asterisks that stand alone between spaces")

                :else
                (recur j (conj out {:t :mark :n length :length length :opens opens :closes closes}) open-brackets)))

            (= c \_)
            (if (and (word-char? (at (dec i))) (word-char? (at (inc i))))
              (recur (inc i) (conj out {:t :text :s "_"}) open-brackets)
              (stop where "an underscore used as a mark; the posts mark with asterisks and keep underscores inside words"))

            (= c \<)
            (let [d (at (inc i))]
              (if (and d (or (Character/isLetter (char d)) (contains? #{\/ \! \?} d)))
                (stop where "raw HTML inside a line")
                (recur (inc i) (conj out {:t :text :s "<"}) open-brackets)))

            (= c \\)
            (stop where "a backslash; the posts escape nothing")

            (= c \&)
            (if (re-find #"^&(?:[A-Za-z][A-Za-z0-9]*|#[0-9]+|#[xX][0-9A-Fa-f]+);" (subs s i))
              (stop where "an HTML entity; the posts write the character itself")
              (recur (inc i) (conj out {:t :text :s "&"}) open-brackets))

            :else ; a tilde
            (if (= (at (inc i)) \~)
              (stop where "struck-out text between two tildes")
              (recur (inc i) (conj out {:t :text :s "~"}) open-brackets))))))))

(defn- pairs?
  "CommonMark's rule of three: when either run may both open and close, the two pair only
  if their lengths do not add up to a multiple of three, unless each is one."
  [opener closer]
  (not (and (or (and (:opens opener) (:closes opener)) (and (:opens closer) (:closes closer)))
            (zero? (mod (+ (:length opener) (:length closer)) 3))
            (not (and (zero? (mod (:length opener) 3)) (zero? (mod (:length closer) 3)))))))

(defn- pair-marks
  "Pairs each run of asterisks that closes with the nearest run before it that opens, and
  wraps what lies between as italic for one asterisk and bold for two. Three against three
  gives bold around italic, <strong><em>, the form the posts use for names. A run left with
  no partner stops the run."
  [marks where]
  (loop [todo (seq marks), out []]
    (if-let [piece (first todo)]
      (if (and (= :mark (:t piece)) (:closes piece))
        (let [p (loop [k (dec (count out))]
                  (cond
                    (neg? k) nil
                    (let [o (nth out k)] (and (= :mark (:t o)) (:opens o) (pairs? o piece))) k
                    :else (recur (dec k))))]
          (cond
            (some? p)
            (let [opener (nth out p)
                  inside (subvec out (inc p))
                  _      (when (some #(= :mark (:t %)) inside)
                           (stop where "an asterisk that opens bold or italic and is never closed"))
                  _      (when (empty? inside)
                           (stop where "bold or italic around nothing"))
                  taken  (cond
                           (and (>= (:n opener) 3) (>= (:n piece) 3)) 1
                           (and (>= (:n opener) 2) (>= (:n piece) 2)) 2
                           :else 1)
                  opener (update opener :n - taken)
                  piece  (update piece :n - taken)
                  out    (-> (subvec out 0 p)
                             (cond-> (pos? (:n opener)) (conj opener))
                             (conj {:t (if (= taken 2) :strong :em) :nodes inside}))]
              (recur (if (pos? (:n piece)) (cons piece (rest todo)) (rest todo)) out))

            (:opens piece)
            (recur (rest todo) (conj out piece))

            :else
            (stop where "an asterisk that closes bold or italic that was never opened")))
        (recur (rest todo) (conj out piece)))
      (do (when (some #(= :mark (:t %)) out)
            (stop where "an asterisk that opens bold or italic and is never closed"))
          out))))

(defn- html-of [nodes]
  (apply str
         (map (fn [{:keys [t s href nodes]}]
                (case t
                  :text   (common/escape-html s)
                  :code   (str "<code>" (common/escape-html s) "</code>")
                  :em     (str "<em>" (html-of nodes) "</em>")
                  :strong (str "<strong>" (html-of nodes) "</strong>")
                  :link   (str "<a href=\"" (common/escape-attribute href) "\">" (html-of nodes) "</a>")))
              nodes)))

(defn- text-of [nodes]
  (apply str
         (map (fn [{:keys [t s nodes]}]
                (case t
                  (:text :code) s
                  (text-of nodes)))
              nodes)))

(defn inline
  "The words of one line as {:text :html}. :html holds the marks as tags, with every link
  address exactly as it was written. :text holds the plain words, with no marks and no
  addresses. where is {:file :line}, named when the line holds something unknown."
  [s where]
  (let [nodes (pair-marks (pieces (str s) where) where)]
    {:text (text-of nodes) :html (html-of nodes)}))

;; ---------------------------------------------------------------------------------------
;; The blocks of one post

(def nav-open "<!-- series-nav -->")
(def nav-close "<!-- /series-nav -->")

(def ^:private nav-line
  "The three lines the series navigation holds, as content/blog/tools/build_blog.py writes them."
  #"\*\*(← Previous:|Next →|Series index:)\*\* \[.+\]\(/[a-z0-9-]+/\)")

(defn- waiting?
  "True when the words hold a placeholder between two curly braces."
  [raw where]
  (let [without (str/replace raw #"\{\{.*?\}\}" "")]
    (when (or (str/includes? without "{{") (str/includes? without "}}"))
      (stop where "two curly braces that open a placeholder with none to close it, or close one that was never opened"))
    (not= without raw)))

(defn- one-line-block
  [kind where words open close]
  (let [{:keys [text html]} (inline words where)]
    (cond-> {:kind kind :line (:line where) :text text :html (str open html close)}
      (waiting? words where) (assoc :waiting true))))

(defn- list-block
  "A list from its lines, each given as [where words]."
  [ordered lines]
  (let [items (mapv (fn [[where words]]
                      (when (str/blank? words) (stop where "a list item with no words"))
                      (inline words where))
                    lines)
        tag   (if ordered "ol" "ul")]
    (cond-> {:kind    :list
             :line    (:line (ffirst lines))
             :ordered ordered
             :text    (str/join "\n" (map :text items))
             :html    (str "<" tag ">\n" (apply str (map #(str "<li>" (:html %) "</li>\n") items)) "</" tag ">")
             :items   items}
      (some (fn [[where words]] (waiting? words where)) lines) (assoc :waiting true))))

(defn- cells
  "The cells of one table row, as the words between its | marks."
  [where line]
  (when (or (< (count line) 2) (not (str/ends-with? line "|")))
    (stop where "a table row that does not end with |"))
  (let [parts (str/split (subs line 1 (dec (count line))) #"\|" -1)]
    (when (some #(odd? (count (re-seq #"`" %))) parts)
      (stop where "a | inside code in a table row"))
    (mapv str/trim parts)))

(defn- table-block
  "A table from its lines, each given as [where line], the header first and the rule second."
  [lines]
  (let [[[head-where head-line] [rule-where rule-line] & body] lines]
    (when-not rule-line
      (stop head-where "a line that starts with | and is no table; a table has a header, a rule of hyphens and rows"))
    (when-not (re-matches #"\|(-+\|)+" rule-line)
      (stop rule-where "a table whose second line is not a rule of hyphens such as |---|---|; colons that align a column are not among the posts' constructs"))
    (when (empty? body)
      (stop rule-where "a table with no rows under its header"))
    (let [width  (count (cells rule-where rule-line))
          row    (fn [[where line]]
                   (let [words (cells where line)]
                     (when (not= width (count words))
                       (stop where (str "a table row of " (count words) " cells under a rule of " width)))
                     (mapv #(inline % where) words)))
          header (row [head-where head-line])
          rows   (mapv row body)
          tr     (fn [tag cells] (str "<tr>\n" (apply str (map #(str "<" tag ">" (:html %) "</" tag ">\n") cells)) "</tr>\n"))]
      (cond-> {:kind   :table
               :line   (:line head-where)
               :text   (str/join "\n" (map #(str/join "\t" (map :text %)) (cons header rows)))
               :html   (str "<table>\n<thead>\n" (tr "th" header) "</thead>\n<tbody>\n"
                            (apply str (map #(tr "td" %) rows)) "</tbody>\n</table>")
               :header header
               :rows   rows}
        (some (fn [[where line]] (waiting? line where)) lines) (assoc :waiting true)))))

(defn read-blocks
  "The blocks of one post's Markdown, in order, each with its :id. numbered is a sequence of
  [line-number words], and file names the post in the sentence that stops the run."
  [file numbered]
  (let [at       (fn [n] {:file file :line n})
        trimmed  (map (fn [[n raw]] [n (str/trimr raw)]) numbered)
        take-run (fn [pred lines] (split-with (fn [[_ line]] (pred line)) lines))]
    (loop [lines (seq trimmed), blocks [], in-nav false, above nil]
      (if-let [[n line] (first lines)]
        (let [where (at n)
              begin (fn []
                      (when above
                        (stop where (str "a line directly under a " (name above) " with no empty line between; in the posts an empty line parts every two blocks, and a paragraph, a heading or a quotation is one line long")))
                      (when (and in-nav (not (re-matches nav-line line)))
                        (stop where "a line inside the series navigation that is none of its three, Previous, Next and Series index")))
              add   (fn [block] (conj blocks (cond-> block in-nav (assoc :nav true))))]
          (cond
            (str/blank? line)
            (recur (rest lines) blocks in-nav nil)

            (= line nav-open)
            (if in-nav
              (stop where "the series navigation opened a second time before it was closed")
              (recur (rest lines) blocks true nil))

            (= line nav-close)
            (if in-nav
              (recur (rest lines) blocks false nil)
              (stop where "the series navigation closed where it was never opened"))

            (re-find #"^\s" line)
            (stop where "a line that starts with a space or a tab; nested lists, indented code and items that run over several lines are not among the posts' constructs")

            (str/starts-with? line "<!--")
            (stop where "an HTML comment other than the two that mark the series navigation")

            (str/starts-with? line "<")
            (stop where "a line of raw HTML")

            (re-find #"^(```|~~~)" line)
            (stop where "a fenced block of code; the posts hold none")

            (re-matches #"(\*\s*){3,}|(-\s*){3,}|(_\s*){3,}|=+" line)
            (stop where "a rule across the page or a heading underlined with = or -")

            (str/starts-with? line "#")
            (let [[_ words] (re-matches #"## (\S.*)" line)
                  [_ hashes] (re-matches #"(#{1,6})\s.*" line)]
              (cond
                (and words (not (str/ends-with? words "#")))
                (do (begin)
                    (recur (rest lines) (add (assoc (one-line-block :heading where words "<h2>" "</h2>") :level 2)) in-nav :heading))

                (and hashes (not= 2 (count hashes)))
                (stop where (str "a heading of level " (count hashes) "; the posts use level 2 alone, written ## and a space"))

                :else
                (stop where "a line that starts with # and is no heading of level 2, written ## and a space, with no # at its end")))

            (str/starts-with? line ">")
            (let [[_ words] (re-matches #"> (\S.*)" line)]
              (cond
                (nil? words)
                (stop where "a quotation whose > is not followed by a space and words")

                (re-find #"^(>|#|\||- |\d+[.)] )" words)
                (stop where "a quotation that holds another quotation, a heading, a list or a table")

                :else
                (do (begin)
                    (recur (rest lines)
                           (add (one-line-block :quote where words "<blockquote>\n<p>" "</p>\n</blockquote>"))
                           in-nav :quote))))

            (re-matches #"[-*+]|\d+[.)]" line)
            (stop where "a list item with no words")

            (str/starts-with? line "- ")
            (let [[run more] (take-run #(str/starts-with? % "- ") lines)]
              (begin)
              (recur more
                     (add (list-block false (mapv (fn [[n line]] [(at n) (str/trim (subs line 2))]) run)))
                     in-nav :list))

            (re-find #"^[*+] " line)
            (stop where "a list marked with * or +; the posts mark a list with a hyphen")

            (re-find #"^\d+\. " line)
            (let [[run more] (take-run #(re-find #"^\d+\. " %) lines)
                  items      (mapv (fn [[n line]] (let [[_ number words] (re-matches #"(\d+)\. (.*)" line)]
                                                    [(at n) (str/trim words) (parse-long number)]))
                                   run)]
              (begin)
              (doseq [[[where _ number] expected] (map vector items (iterate inc 1))]
                (when (not= number expected)
                  (stop where (str "a numbered list that says " number " where it counts " expected))))
              (recur more (add (list-block true (mapv (fn [[where words _]] [where words]) items))) in-nav :list))

            (re-find #"^\d+\) " line)
            (stop where "a numbered list written with a bracket; the posts write 1. 2. 3.")

            (str/starts-with? line "|")
            (let [[run more] (take-run #(str/starts-with? % "|") lines)]
              (begin)
              (recur more (add (table-block (mapv (fn [[n line]] [(at n) line]) run))) in-nav :table))

            (re-find #"^\[[^\]]+\]:" line)
            (stop where "a link definition")

            :else
            (do (begin)
                (recur (rest lines) (add (one-line-block :paragraph where line "<p>" "</p>")) in-nav :paragraph))))
        (do (when in-nav
              (stop {:file file} "the series navigation is opened and never closed"))
            (vec (map-indexed (fn [i block] (assoc block :id (format "b%03d" (inc i)))) blocks)))))))

;; ---------------------------------------------------------------------------------------
;; One post

(defn count-words
  "The number of words in plain text. A word is a run of characters between spaces that
  holds a letter or a digit, so 6:50.000 is one word and an arrow alone is none."
  [text]
  (count (filter #(re-find #"[\p{L}\p{N}]" %) (str/split (str text) #"\s+"))))

(defn words-of
  "The words a reader is given by these blocks, every block except those marked :nav or
  :waiting."
  [blocks]
  (reduce + (map (comp count-words :text) (remove #(or (:nav %) (:waiting %)) blocks))))

(def ^:private front-matter-keys
  "What the front matter of every post has."
  #{:title :slug :excerpt :tags :author :meta_title :meta_description :pillar :series_order :prev :next})

(def ^:private front-matter-of-the-blog
  "What a post may have besides, for the Ghost import alone."
  #{:feature_image_alt :canonical :status})

(defn- slug-of
  "A neighbour named in the front matter, /slug/, as its slug, and nil for none."
  [where field value]
  (when (some? value)
    (or (second (re-matches #"/([a-z0-9]+(?:-[a-z0-9]+)*)/" (str value)))
        (stop where (str "the front matter's " (name field) " is " (pr-str value) " where it names a post as /slug/ or is null")))))

(defn- front-matter
  [where text]
  (let [given (try (yaml/parse-string text)
                   (catch Exception e
                     (stop where (str "front matter that is not YAML: " (first (str/split-lines (str (ex-message e))))))))
        _     (when-not (map? given) (stop where "front matter that is not a list of keys and values"))
        given (into {} given)
        extra (remove (into front-matter-of-the-blog front-matter-keys) (keys given))
        gone  (remove (set (keys given)) front-matter-keys)]
    (when (seq extra)
      (stop where (str "front matter with a key this reader does not know: " (str/join ", " (map name extra)))))
    (when (seq gone)
      (stop where (str "front matter without " (str/join ", " (sort (map name gone))))))
    (doseq [k [:title :slug :excerpt :author :meta_title :meta_description :pillar]]
      (when-not (and (string? (k given)) (not (str/blank? (k given))))
        (stop where (str "the front matter's " (name k) " is " (pr-str (k given)) " where it is words"))))
    (when-not (re-matches #"[a-z0-9]+(?:-[a-z0-9]+)*" (:slug given))
      (stop where (str "the slug " (pr-str (:slug given)) " is not lower-case words and digits joined by hyphens")))
    (when-not (and (sequential? (:tags given)) (every? string? (:tags given)))
      (stop where "the front matter's tags are not a list of words"))
    (when-not (integer? (:series_order given))
      (stop where (str "the front matter's series_order is " (pr-str (:series_order given)) " where it is a whole number")))
    given))

(defn without
  "A line of a post without the sentences the edition leaves out, which are the ones that offer
  what its site does not have."
  ([line] (without line (:without common/edition)))
  ([line sentences]
   (reduce (fn [line sentence]
             (-> line (str/replace (str " " sentence) "") (str/replace sentence "")))
           line
           sentences)))

(defn read-post
  "One post file as the manifest holds it, with its blocks. Its :source is the file's place
  inside the repository."
  [file]
  (let [source (relative file)
        where  {:file source}
        number (or (second (re-matches #"(\d\d)-[a-z0-9]+(?:-[a-z0-9]+)*\.md" (fs/file-name file)))
                   (stop where "a post is named NN-slug.md, two digits, a hyphen and lower-case words joined by hyphens"))
        lines  (-> (common/read-text file) (str/replace "\r\n" "\n") (str/replace #"^\uFEFF" "") (str/split #"\n" -1) vec)
        close  (first (keep-indexed (fn [i line] (when (and (pos? i) (= "---" line)) i)) lines))
        _      (when-not (and (= "---" (first lines)) close)
                 (stop where "a post opens with front matter between two lines of three hyphens"))
        given  (front-matter where (str/join "\n" (subvec lines 1 close)))
        blocks (read-blocks source (map-indexed (fn [i line] [(+ close 2 i) (without line)]) (subvec lines (inc close))))]
    {:n                (parse-long number)
     :slug             (:slug given)
     :title            (:title given)
     :excerpt          (:excerpt given)
     :author           (:author given)
     :pillar           (:pillar given)
     :series-order     (:series_order given)
     :prev             (slug-of where :prev (:prev given))
     :next             (slug-of where :next (:next given))
     :tags             (vec (:tags given))
     :meta-title       (:meta_title given)
     :meta-description (:meta_description given)
     :source           source
     :words            (words-of blocks)
     :blocks           blocks}))

;; ---------------------------------------------------------------------------------------
;; The pillars and the index

(defn read-pillars
  "The pillars in reading order, from the table of PILLARS.md. :id is the Ghost tag the
  front matter of a post names, :title is the name of the pillar, :need and :question are
  the reader's need and the question the pillar answers, and :promise is the promise under
  the pillar's own heading, for the pillars that have one. :description is the question and
  then the promise with its first letter raised, the way an excerpt of the series restates
  the question and answers it."
  [file]
  (let [source   (relative file)
        numbered (map-indexed (fn [i line] [(inc i) (str/trimr line)])
                              (str/split-lines (str/replace (or (common/read-text file) "") "\r\n" "\n")))
        row      (fn [[n line]] (cells {:file source :line n} line))
        table    (->> numbered
                      (drop-while (fn [[_ line]] (not (and (str/starts-with? line "|") (str/includes? line "Ghost tag (slug)")))))
                      (take-while (fn [[_ line]] (str/starts-with? line "|"))))
        _        (when (< (count table) 3)
                   (stop {:file source} "the table of pillars, with the columns Pillar, Ghost tag (slug), Reader need and Reader question it answers, was not found"))
        columns  (zipmap (row (first table)) (range))
        column   (fn [title in-row]
                   (nth in-row
                        (or (columns title)
                            (stop {:file source} (str "the table of pillars has no column named " title)))
                        nil))
        plain    (fn [words where] (:text (inline words where)))
        promises (loop [lines numbered, pillar nil, found {}]
                   (if-let [[n line] (first lines)]
                     (let [heading (second (re-matches #"## Pillar (\d+): .*" line))
                           promise (second (re-matches #"\*\*Promise:\*\* (.+)" line))]
                       (cond
                         heading                   (recur (rest lines) heading found)
                         (str/starts-with? line "## ") (recur (rest lines) nil found)
                         (and pillar promise)      (recur (rest lines) pillar (assoc found pillar (plain promise {:file source :line n})))
                         :else                     (recur (rest lines) pillar found)))
                     found))]
    (vec
     (for [[n _ :as numbered-line] (drop 2 table)]
       (let [where    {:file source :line n}
             in-row   (row numbered-line)
             id       (or (second (re-matches #"`([a-z0-9]+(?:-[a-z0-9]+)*)`" (str (column "Ghost tag (slug)" in-row))))
                          (stop where "a pillar whose Ghost tag is not one slug written as code"))
             title    (plain (column "Pillar" in-row) where)
             question (str/replace (plain (column "Reader question it answers" in-row) where) #"^\"|\"$" "")
             promise  (get promises (column "#" in-row))]
         (when (or (str/blank? title) (str/blank? question))
           (stop where "a pillar without a name or without the question it answers"))
         (cond-> {:id          id
                  :title       title
                  :description (if promise
                                 (str question " " (str/upper-case (subs promise 0 1)) (subs promise 1))
                                 question)
                  :need        (plain (column "Reader need" in-row) where)
                  :question    question}
           promise (assoc :promise promise)))))))

(defn read-index
  "The posts in the reading order of INDEX.md, each as its file's place inside the repository."
  [file]
  (mapv #(str "content/blog/posts/" (second %))
        (re-seq #"\]\(posts/([^)\s]+\.md)\)" (or (common/read-text file) ""))))

;; ---------------------------------------------------------------------------------------
;; The whole series

(defn base-url
  "The base address of the public guide, always ending with a slash, or nil while the site
  has no address. It is the one the edition gives unless the environment variable
  GUIDE_BASE_URL gives another."
  ([] (base-url (System/getenv "GUIDE_BASE_URL")))
  ([given]
   (when-let [url (if (str/blank? given) (:base-url common/edition) (str/trim given))]
     (when-not (re-matches #"https?://[^\s/]+(/\S*)?" url)
       (stop nil (str "The base address is " (pr-str url) ", which is no full web address such as https://example.org/guide/")))
     (if (str/ends-with? url "/") url (str url "/")))))

(defn- links
  "Every link address in a block's HTML."
  [block]
  (map #(common/html->text (second %)) (re-seq #"<a href=\"([^\"]*)\">" (:html block))))

(defn- check-series
  "Looks that the posts agree with each other, with the pillars and with INDEX.md, and stops
  the run on the first thing that does not."
  [posts pillars index]
  (let [slugs (set (map :slug posts))
        hub   (:slug (first posts))]
    (doseq [[slug n] (frequencies (map :slug posts)) :when (> n 1)]
      (stop {:file (:source (some #(when (= slug (:slug %)) %) posts))} (str "the slug " slug " is the slug of " n " posts")))
    (when (> (count (set (map :author posts))) 1)
      (stop {:file "content/blog/posts"} (str "the posts name more than one author: " (str/join ", " (sort (set (map :author posts)))))))
    (doseq [[before post after] (map vector (cons nil posts) posts (concat (rest posts) [nil]))]
      (let [where {:file (:source post)}]
        (when (not= (:n post) (:series-order post))
          (stop where (str "the file is numbered " (:n post) " and its series_order is " (:series-order post))))
        (when-not (some #(= (:pillar post) (:id %)) pillars)
          (stop where (str "the pillar " (:pillar post) " is not in the table of content/blog/PILLARS.md")))
        (when (not= (:prev post) (:slug before))
          (stop where (str "the front matter's prev is " (pr-str (:prev post)) " and the post before it in reading order is " (pr-str (:slug before)) "; content/blog/tools/build_blog.py writes both again")))
        (when (not= (:next post) (:slug after))
          (stop where (str "the front matter's next is " (pr-str (:next post)) " and the post after it in reading order is " (pr-str (:slug after)) "; content/blog/tools/build_blog.py writes both again")))
        (doseq [block (:blocks post)
                :let  [where (assoc where :line (:line block))]]
          (doseq [address (links block)]
            (if (str/starts-with? address "/")
              (when-not (contains? slugs (second (re-matches #"/([^/]+)/" address)))
                (stop where (str "a link to " address ", which is no post of the series")))
              (when-not (re-matches #"https?://\S+" address)
                (stop where (str "a link to " address ", which is neither a post of the series, written /slug/, nor a full web address")))))
          (when (:nav block)
            (let [address (first (links block))
                  [label wanted] (cond
                                   (str/starts-with? (:text block) "← Previous:") ["Previous" (:prev post)]
                                   (str/starts-with? (:text block) "Next →")      ["Next" (:next post)]
                                   :else                                          ["Series index" hub])]
              (when (not= address (str "/" wanted "/"))
                (stop where (str "the series navigation's " label " points at " address " where the manifest has " (pr-str wanted) "; content/blog/tools/build_blog.py writes the navigation again"))))))))
    (when (not= index (mapv :source posts))
      (let [[listed held] (first (remove (fn [[a b]] (= a b)) (map vector (concat index (repeat nil)) (concat (map :source posts) [nil]))))]
        (stop {:file "content/blog/INDEX.md"} (str "the index lists " (pr-str listed) " where the posts' own order has " (pr-str held) "; content/blog/tools/build_blog.py writes the index again"))))))

(defn assemble
  "The manifest, from posts already read, the pillars and the reading order of INDEX.md."
  [posts pillars index base]
  (let [posts (vec (sort-by :series-order posts))]
    (when (empty? posts)
      (stop {:file "content/blog/posts"} "no post was found"))
    (check-series posts pillars index)
    {:site    (into {} (remove (comp nil? val))
                    {:name        site-name
                     :series      series
                     :base-url    base
                     :author      (:author (first posts))
                     :language    language
                     :description (:excerpt (first posts))
                     :hub         (:slug (first posts))
                     :repository  (:repository common/edition)
                     :app         (:app common/edition)})
     :pillars pillars
     :posts   (mapv #(dissoc % :author) posts)}))

(defn post-files
  "The files of the posts folder, in the order of their names."
  []
  (sort (map str (fs/glob common/posts-dir "*.md"))))

(defn build
  "Reads every post afresh and returns the manifest. It writes nothing."
  []
  (assemble (mapv read-post (post-files))
            (read-pillars common/pillars-file)
            (read-index common/index-file)
            (base-url)))

(defn public-form
  "The manifest as the public sees it in speedrunning-guide/manifest.json: the site, the pillars and
  for each post its number, slug, title, excerpt, pillar and words, without the blocks."
  [manifest]
  (let [{:keys [site pillars posts]} manifest]
    (array-map
     "site"    (into (array-map) (remove (comp nil? val))
                     (array-map "name" (:name site) "series" (:series site) "baseUrl" (:base-url site)
                                "author" (:author site) "language" (:language site)
                                "description" (:description site) "hub" (:hub site) "repository" (:repository site)))
     "pillars" (mapv #(array-map "id" (:id %) "title" (:title %) "description" (:description %)) pillars)
     "posts"   (mapv #(array-map "n" (:n %) "slug" (:slug %) "title" (:title %) "excerpt" (:excerpt %)
                                 "pillar" (:pillar %) "words" (:words %))
                     posts))))

(defn json-text
  "The public form as the text of manifest.json."
  [manifest]
  (str (json/generate-string (public-form manifest)
                             {:pretty (json/create-pretty-printer
                                       (assoc json/default-pretty-print-options
                                              :indent-arrays? true
                                              :object-field-value-separator ": "))})
       "\n"))

(defn tally
  "The numbers bb guide:manifest prints, counted from a manifest."
  [manifest]
  (let [posts   (:posts manifest)
        blocks  (mapcat :blocks posts)
        tags    (fn [pattern] (reduce + (map #(count (re-seq pattern (:html %))) blocks)))
        waiting (for [post posts
                      :let [n (count (filter :waiting (:blocks post)))]
                      :when (pos? n)]
                  {:n (:n post) :slug (:slug post) :blocks n})]
    {:posts      (count posts)
     :blocks     (count blocks)
     :words      (reduce + (map :words posts))
     :nav-words  (reduce + (map (comp count-words :text) (filter :nav blocks)))
     :held-words (reduce + (map (comp count-words :text) (filter :waiting blocks)))
     :waiting    (vec waiting)
     :kinds      (into {} (map (fn [kind] [kind (count (filter #(= kind (:kind %)) blocks))])
                               [:heading :paragraph :list :table :quote :code :image]))
     :nav-blocks (count (filter :nav blocks))
     :items      (reduce + (map (comp count :items) blocks))
     :rows       (reduce + (map (comp count :rows) blocks))
     :marks      {:bold (tags #"<strong>") :italic (tags #"<em>") :links (tags #"<a ") :code (tags #"<code>")}}))

(defn make!
  "The stage. Reads the posts, each one afresh only when it or the reader has changed since
  the last run, writes publish/build/manifest.edn and speedrunning-guide/manifest.json, and returns
  the manifest with what it did."
  []
  (let [code     (common/hash-of [(mapv common/read-text reader-files) (:without common/edition)])
        before   (try (common/read-edn (common/manifest-file)) (catch Exception _ nil))
        held     (into {} (map (juxt :source identity)) (:posts before))
        author   (get-in before [:site :author])
        read     (mapv (fn [file]
                         (let [source (relative file)
                               hash   (common/hash-of [code (common/read-text file)])
                               kept   (when (common/unchanged? :manifest source hash) (get held source))]
                           {:source source
                            :hash   hash
                            :fresh  (nil? kept)
                            :post   (if kept (assoc kept :author author) (read-post file))}))
                       (post-files))
        manifest (assemble (mapv :post read)
                           (read-pillars common/pillars-file)
                           (read-index common/index-file)
                           (base-url))
        wrote    {:edn  (common/write-edn! (common/manifest-file) manifest)
                  :json (common/write-text! (common/public-path (common/public-rel :manifest)) (json-text manifest))}]
    (doseq [{:keys [source hash fresh]} read :when fresh]
      (common/remember! :manifest source hash))
    {:manifest manifest
     :fresh    (count (filter :fresh read))
     :kept     (count (remove :fresh read))
     :wrote    wrote}))

(defn- report
  [{:keys [manifest fresh kept wrote]}]
  (let [{:keys [posts blocks words nav-words held-words waiting kinds nav-blocks items rows marks]} (tally manifest)
        said (fn [file written] (str (relative file) (if written " written" " unchanged") ", " (fs/size file) " bytes"))]
    (println (str "posts " posts ", read " fresh ", unchanged since the last run " kept))
    (println (str "blocks " blocks ", of which " nav-blocks " are series navigation"))
    (println (str "words " words ", and " nav-words " more in series navigation and " held-words " in waiting placeholders"))
    (println (str "waiting placeholders " (reduce + (map :blocks waiting))
                  (when (seq waiting)
                    (str ", in " (str/join " and " (map #(str "post " (format "%02d" (:n %)) " " (:slug %)) waiting))))))
    (println (str "block kinds: " (str/join ", " (map (fn [[kind n]] (str (name kind) " " n)) kinds))))
    (println (str "inside them: list items " items ", table rows " rows ", bold " (:bold marks) ", italic " (:italic marks)
                  ", links " (:links marks) ", code " (:code marks)))
    (println (str "base address " (or (get-in manifest [:site :base-url]) "none yet")))
    (println (said (common/manifest-file) (:edn wrote)))
    (println (said (common/public-path (common/public-rel :manifest)) (:json wrote)))))

(defn -main
  "bb guide:manifest."
  [& _]
  (try
    (report (make!))
    (catch clojure.lang.ExceptionInfo e
      (if (:stop (ex-data e))
        (do (binding [*out* *err*] (println (ex-message e)))
            (System/exit 1))
        (throw e)))))
