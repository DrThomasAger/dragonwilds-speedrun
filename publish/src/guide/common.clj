(ns guide.common
  "What every stage of the public guide shares.

  It holds the locations the contract names, text and EDN read and written as UTF-8, a hash
  of a value, a helper that runs a command, the reading of the manifest, the one function
  through which publish/build/media.edn is written, and the runner behind bb guide:test.

  The contract is publish/Contract.smile. Each stage is one namespace beside this one and
  runs as bb guide:NAME from the root of the repository."
  (:require [babashka.fs :as fs]
            [babashka.process :as process]
            [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.test :as t])
  (:import [java.nio.channels FileChannel]
           [java.nio.file OpenOption StandardOpenOption]
           [java.security MessageDigest]))

;; ---------------------------------------------------------------------------------------
;; Locations

(def root
  "The repository, found from where this file lies, so a stage works from any folder."
  (str (fs/normalize (fs/path (fs/parent *file*) ".." ".." ".."))))

(defn in-root
  "A location inside the repository."
  [& parts]
  (str (apply fs/path root parts)))

(def edition-file
  "The file that says whose guide is made. It is publish/edition.edn, the guide of the Raid
  Lab, unless the environment variable GUIDE_EDITION names the file of another site."
  (str (fs/normalize (fs/absolutize (or (System/getenv "GUIDE_EDITION") (in-root "publish" "edition.edn"))))))

(def edition
  "What the edition file says.
    :name           the name of the site, on every page, slide and feed
    :base-url       the full address of the public folder, or none while the site has no
                    address, and then the pages name none and no feed is written
    :posts          the folder of the posts
    :without        sentences of the posts that offer what this site does not have. The
                    manifest leaves them out, each written here as the posts write it
    :look           the folder with brand.css and brand.edn
    :public-files   the folder the public files go to
    :working-files  the folder the working files go to
    :repository     the address of the source, or none where the pages name no source
    :app            the last card of the index, {:title :words :link :href}, or none
    :says           words of this site alone and how a voice says them, read with
                    publish/lexicon.edn
    :never          names no public file of this site may have, which bb guide:check looks for
  Every folder is read from the folder of the edition file."
  (edn/read-string (slurp edition-file :encoding "UTF-8")))

(defn- of-edition
  "A folder of the edition, or a location inside it."
  [k & parts]
  (str (fs/normalize (apply fs/path (fs/parent edition-file) (get edition k) parts))))

(def posts-dir     (of-edition :posts))
(def index-file    (in-root "content" "blog" "INDEX.md"))
(def pillars-file  (in-root "content" "blog" "PILLARS.md"))
(def style-file    (in-root "content" "blog" "STYLE.md"))
(def contract-file (in-root "publish" "Contract.smile"))
(def source-dir    (in-root "publish" "src" "guide"))
(def test-dir      (in-root "publish" "test" "guide"))
(def brand-css     (of-edition :look "brand.css"))
(def brand-edn     (of-edition :look "brand.edn"))
(def voice-file    (in-root "publish" "voice.edn"))

(def ^:dynamic *build-dir*
  "Where working files go, publish/build for the Raid Lab, which git leaves out. A test binds
  it to a scratch folder so the real working files stay as they are."
  (of-edition :working-files))

(def ^:dynamic *public-dir*
  "Where public files go, speedrunning-guide at the root of the repository for the Raid Lab,
  which is committed."
  (of-edition :public-files))

(defn build-path
  "A location inside the working folder."
  [& parts]
  (str (apply fs/path *build-dir* parts)))

(defn public-path
  "A location inside the public folder."
  [& parts]
  (str (apply fs/path *public-dir* parts)))

(defn manifest-file [] (build-path "manifest.edn"))
(defn media-file    [] (build-path "media.edn"))
(defn script-file   [slug] (build-path "script" (str slug ".edn")))
(defn timing-file   [slug] (build-path "timing" (str slug ".edn")))

(defn public-rel
  "The place of a public file inside the public folder, as the contract names it, with
  forward slashes. With a slug it is a file of one post, (public-rel :mp3 slug). Without a
  slug it is a file of the whole guide, (public-rel :feed)."
  ([kind]
   (case kind
     :index     "index.html"
     :feed      "feed.xml"
     :podcast   "podcast.xml"
     :sitemap   "sitemap.xml"
     :cover     "cover.jpg"
     :brand-css "brand.css"
     :guide-css "guide.css"
     :manifest  "manifest.json"))
  ([kind slug]
   (case kind
     :page   (str slug "/index.html")
     :mp3    (str "audio/" slug ".mp3")
     :mp4    (str "video/" slug ".mp4")
     :vtt    (str "video/" slug ".vtt")
     :poster (str "video/" slug ".jpg"))))

(defn address
  "The full public address of a place inside the public folder. site is the :site of the
  manifest, whose :base-url ends with a slash."
  [site rel]
  (str (:base-url site) rel))

(defn page-address
  "The full public address of one post's page, which is its folder with a closing slash."
  [site slug]
  (address site (str slug "/")))

(defn scratch-dir
  "A folder outside the repository for what a stage fetches or draws and can make again. It
  is the environment variable GUIDE_SCRATCH when that is set, and otherwise a folder named
  guide inside the temporary folder of the machine."
  []
  (or (System/getenv "GUIDE_SCRATCH")
      (str (fs/path (or (System/getenv "TMPDIR") (System/getProperty "java.io.tmpdir")) "guide"))))

(defn browser
  "The browser that draws a page from the command line. It is the environment variable
  GUIDE_BROWSER when that is set, and otherwise the Chromium the contract names."
  []
  (or (System/getenv "GUIDE_BROWSER") "/opt/pw-browsers/chromium"))

;; ---------------------------------------------------------------------------------------
;; Text

(defn read-text
  "The text of a file as UTF-8, or nil when the file does not exist."
  [file]
  (when (fs/exists? file)
    (slurp (str file) :encoding "UTF-8")))

(defn- put-in-place!
  "Moves a finished file onto its name in one step, so a reader sees the old file or the new
  one and never half of either."
  [part file]
  (try
    (fs/move part file {:replace-existing true :atomic-move true})
    (catch Exception _
      (fs/move part file {:replace-existing true}))))

(defn write-text!
  "Writes text to a file as UTF-8 and makes its folders. A file that already holds the same
  text is left untouched, so a second run changes no byte and no date. Returns true when it
  wrote."
  [file text]
  (if (= text (read-text file))
    false
    (let [part (str file ".part-" (.pid (java.lang.ProcessHandle/current)) "-" (.getId (Thread/currentThread)))]
      (when-let [parent (fs/parent file)]
        (fs/create-dirs parent))
      (spit part text :encoding "UTF-8")
      (put-in-place! part (str file))
      true)))

(defn escape-html
  "Text made safe to stand between two tags."
  [s]
  (-> (str s)
      (str/replace "&" "&amp;")
      (str/replace "<" "&lt;")
      (str/replace ">" "&gt;")))

(defn escape-attribute
  "Text made safe to stand inside a double-quoted attribute."
  [s]
  (str/replace (escape-html s) "\"" "&quot;"))

(defn html->text
  "The words of a piece of HTML, with every tag removed and the entities of escape-html and
  escape-attribute turned back into their characters."
  [html]
  (-> (str html)
      (str/replace #"<[^>]*>" "")
      (str/replace "&lt;" "<")
      (str/replace "&gt;" ">")
      (str/replace "&quot;" "\"")
      (str/replace "&#39;" "'")
      (str/replace "&amp;" "&")))

;; ---------------------------------------------------------------------------------------
;; EDN, written the same way every time

(def ^:private contract-order
  "The keys of the contract in the order the contract names them. A map is written with
  these first and in this order, and any other key after them by name."
  (zipmap [:site :pillars :posts
           :name :series :base-url :author :language
           :id :n :slug :title :excerpt :description :pillar :series-order :prev :next :tags
           :meta-title :meta-description :source :words :blocks
           :block :kind :level :text :html :items :header :rows
           :voice :duration :utterances :say :show :start :end
           :mp3 :mp4 :vtt :poster :path :bytes :seconds :width :height]
          (range)))

(defn- in-order
  "The entries of a map in the one order it is always written in."
  [m]
  (sort-by (fn [[k _]] [(get contract-order k Long/MAX_VALUE) (pr-str k)]) m))

(defn- one-line
  "A value as EDN on one line. Equal values give equal lines, whatever order their maps
  were built in, and a list reads the same as a vector."
  [x]
  (cond
    (map? x)        (str "{" (str/join ", " (map (fn [[k v]] (str (one-line k) " " (one-line v))) (in-order x))) "}")
    (set? x)        (str "#{" (str/join " " (sort (map one-line x))) "}")
    (sequential? x) (str "[" (str/join " " (map one-line x)) "]")
    :else           (pr-str x)))

(def ^:private margin 100)

(defn- laid-out
  "A value as EDN a person can read: on one line where it fits, and otherwise one entry or
  one member to a line."
  [x indent]
  (let [line (one-line x)]
    (if (or (not (coll? x)) (empty? x) (<= (+ indent (count line)) margin))
      line
      (let [pad (apply str "\n" (repeat (inc indent) " "))]
        (cond
          (map? x) (str "{"
                        (str/join pad (for [[k v] (in-order x)]
                                        (let [key-text (one-line k)]
                                          (str key-text " " (laid-out v (+ indent 2 (count key-text)))))))
                        "}")
          (set? x) (str "#{" (str/join (str pad " ") (sort (map #(laid-out % (+ indent 2)) x))) "}")
          :else    (str "[" (str/join pad (map #(laid-out % (inc indent)) x)) "]"))))))

(defn edn-text
  "A value as the EDN text write-edn! puts in a file."
  [value]
  (str (laid-out value 0) "\n"))

(defn read-edn
  "The value in an EDN file read as UTF-8, or nil when the file does not exist."
  [file]
  (some-> (read-text file) edn/read-string))

(defn write-edn!
  "Writes a value to an EDN file as UTF-8, laid out for a person to read and always in the
  same order, so the same value gives the same bytes. Returns true when it wrote."
  [file value]
  (write-text! file (edn-text value)))

;; ---------------------------------------------------------------------------------------
;; Hashes

(defn- hex
  [^bytes digest]
  (let [text (.toString (BigInteger. 1 digest) 16)]
    (str (apply str (repeat (- 64 (count text)) "0")) text)))

(defn hash-of
  "The SHA-256 of a value, as 64 hexadecimal characters. Equal values give the same hash,
  whatever order their maps were built in. A stage hashes what it reads for one post and
  leaves the post alone when the hash is the one it remembered."
  [value]
  (hex (.digest (MessageDigest/getInstance "SHA-256") (.getBytes ^String (one-line value) "UTF-8"))))

(defn file-hash
  "The SHA-256 of the bytes of a file, as 64 hexadecimal characters, or nil when the file
  does not exist."
  [file]
  (when (fs/exists? file)
    (hex (.digest (MessageDigest/getInstance "SHA-256") (fs/read-all-bytes file)))))

;; ---------------------------------------------------------------------------------------
;; Commands

(defn run-command
  "Runs a command, given as a sequence of words, and waits for it to end. Returns its exit
  code and everything it printed, {:exit 0 :out \"...\" :err \"...\"}. A command that fails
  is told by its exit code, and a program that is not installed comes back as exit 127 with
  the reason in :err. opts may hold :dir, the folder to run in, :in, the text it reads,
  :env, a map of variables added to the environment, and :timeout, the milliseconds after
  which a command still running is stopped with all it started and comes back as exit 124
  with :timed-out true and what it had printed so far."
  ([command] (run-command command {}))
  ([command {:keys [dir in env timeout]}]
   (try
     (let [opts    (cond-> {:out :string :err :string}
                     dir (assoc :dir (str dir))
                     in  (assoc :in in)
                     env (assoc :extra-env env))
           running (apply process/process opts (map str command))
           ended   (if timeout (deref running timeout nil) @running)]
       (if ended
         {:exit (:exit ended) :out (:out ended) :err (:err ended)}
         (let [stopped (do (process/destroy-tree running) @running)]
           {:exit      124
            :out       (:out stopped)
            :err       (str (:err stopped) "Stopped after " timeout " milliseconds.")
            :timed-out true})))
     (catch java.io.IOException e
       {:exit 127 :out "" :err (ex-message e)}))))

;; ---------------------------------------------------------------------------------------
;; One writer at a time

(defonce ^:private gate (Object.))

(defn update-edn!
  "Reads an EDN file, gives its value, nil when there is no file yet, to f with args, and
  writes what f returns, all while it holds the lock of that file. The lock is a file of the
  same name ending in .lock, held against other programs, and a gate held against other
  threads of this one, so two writers never lose each other's work. Returns the new value."
  [file f & args]
  (locking gate
    (fs/create-dirs (fs/parent file))
    (with-open [channel (FileChannel/open (fs/path (str file ".lock"))
                                          (into-array OpenOption [StandardOpenOption/CREATE
                                                                  StandardOpenOption/WRITE]))]
      (.lock channel)
      (let [value (apply f (read-edn file) args)]
        (write-edn! file value)
        value))))

;; ---------------------------------------------------------------------------------------
;; The manifest and the media

(defn manifest
  "The manifest that guide.manifest wrote, publish/build/manifest.edn. Its :site holds :name,
  :series, :base-url, :author and :language, its :pillars are in reading order, and its
  :posts are in reading order, each with its :blocks."
  []
  (or (read-edn (manifest-file))
      (throw (ex-info "publish/build/manifest.edn is not written yet. Run bb guide:manifest first."
                      {:file (manifest-file)}))))

(defn post-of
  "The post of a manifest that has this slug, or nil."
  [manifest slug]
  (some #(when (= slug (:slug %)) %) (:posts manifest)))

(defn media
  "What publish/build/media.edn holds, a map from slug to what exists in public for that
  post. It is empty when no stage has written yet, and a slug or an entry that is missing
  means a file that does not exist yet."
  []
  (or (read-edn (media-file)) {}))

(defn merge-media!
  "The one way media.edn is written. Merges entry, such as
  {:mp3 {:path \"audio/SLUG.mp3\" :bytes 1717 :seconds 44.0}}, into what the file holds for
  slug, while it has the file locked, and returns the whole map. An entry whose value is nil
  takes that entry away, for a file that is gone."
  [slug entry]
  (update-edn! (media-file)
               (fn [held]
                 (let [merged (into {} (remove (comp nil? val)) (merge (get held slug) entry))]
                   (if (seq merged)
                     (assoc (or held {}) slug merged)
                     (dissoc (or held {}) slug))))))

;; ---------------------------------------------------------------------------------------
;; Leaving a post alone when nothing it reads has changed

(defn- hashes-file [stage]
  (build-path "hashes" (str (name stage) ".edn")))

(defn unchanged?
  "True when the last run of this stage remembered this hash for this key. The key is most
  often a slug and the hash is hash-of everything the stage reads for it. A stage also
  looks that its own files are still there before it leaves a post alone."
  [stage k hash]
  (= hash (get (read-edn (hashes-file stage)) k)))

(defn remember!
  "Remembers the hash of what a stage read for a key, once the stage has written its files."
  [stage k hash]
  (update-edn! (hashes-file stage) assoc k hash)
  hash)

;; ---------------------------------------------------------------------------------------
;; bb guide:test

(defn test-namespaces
  "Every test namespace of the guide, one for each file of publish/test/guide whose name
  ends in _test.clj, in the order of their names."
  []
  (->> (fs/glob test-dir "*_test.clj")
       (map #(-> (fs/file-name %) (str/replace #"\.clj$" "") (str/replace "_" "-")))
       sort
       (mapv #(symbol (str "guide." %)))))

(defn- named?
  "A test namespace answers to its full name, to its name without guide., and to the name of
  its stage alone, so guide.manifest-test, manifest-test and manifest all mean the same."
  [namespace-name wanted]
  (let [full (str namespace-name)]
    (contains? #{full (str/replace full #"^guide\." "") (str/replace full #"^guide\.|-test$" "")}
               wanted)))

(defn- run-one
  [namespace-name]
  (try
    (require namespace-name)
    (select-keys (t/run-tests namespace-name) [:test :pass :fail :error])
    (catch Throwable e
      (println (str "The namespace " namespace-name " did not load: " (ex-message e)))
      {:test 0 :pass 0 :fail 0 :error 1})))

(defn- result-line
  [label {:keys [test pass fail error]}]
  (str label ": " test " tests, " (+ pass fail error) " assertions, " fail " failures, " error " errors"))

(defn run-tests
  "The task bb guide:test. With no name it runs every test namespace. With names after it,
  it runs those alone, since several agents write their stages at the same time and each
  judges its own. It prints one line for each namespace and one for all of them, and exits
  with 1 when a test fails or a name matches nothing."
  [& names]
  (let [all     (test-namespaces)
        unknown (remove (fn [wanted] (some #(named? % wanted) all)) names)
        chosen  (if (seq names)
                  (filterv (fn [namespace-name] (some #(named? namespace-name %) names)) all)
                  all)]
    (if (seq unknown)
      (do (println (str "No test namespace is named " (str/join ", " unknown) ". There are " (str/join ", " all) "."))
          (System/exit 1))
      (let [results (mapv (fn [namespace-name] [namespace-name (run-one namespace-name)]) chosen)
            total   (apply merge-with + {:test 0 :pass 0 :fail 0 :error 0} (map second results))]
        (println)
        (doseq [[namespace-name result] results]
          (println (result-line namespace-name result)))
        (println (result-line (str "all " (count results) " test namespaces") total))
        (flush)
        (System/exit (if (zero? (+ (:fail total) (:error total))) 0 1))))))

(defn -main
  "The task bb guide:test, which is run-tests."
  [& names]
  (apply run-tests names))
