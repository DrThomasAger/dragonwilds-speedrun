(ns guide.script
  "Feature 2 of the public guide, the Spoken Script.

  Turns each post of publish/build/manifest.edn into the words a voice reads aloud, one
  utterance at a time, and writes publish/build/script/SLUG.edn, {:slug :utterances}. The
  audio, the captions and the slides all follow this one sequence.

  An utterance holds :id, :block, :kind, :say and :show. :show is the post's own words with
  marks and addresses removed, at most 280 characters. :say is the same words as a voice
  reads them, in letters, spaces and . , ; : ? ! ' \" - alone, with no digit, no sign and no
  parenthesis left in it.

  The utterances of one post, in order:
    one of :kind :opening, which says the title, the series and the author
    a heading, as one utterance
    a paragraph, cut where sentences end into the fewest utterances of at most 280
      characters, and among those into the most even ones
    a list, one utterance for each item, and more only for an item over 280 characters;
      an item of a numbered list shows its number
    a quotation, cut like a paragraph, whose first utterance is introduced in :say by who
      said it; every utterance of it holds that name under :who
    a table, one utterance that names its columns and one for each row; a row is said as
      a sentence that names each column before its value, and shows the words of its cells
      with a middle dot between two; a row utterance holds :row, counted from 0
    one of :kind :closing, which names the next post, or the series hub after the last
      post, and says where the guide is read, heard and watched
  A list utterance holds :item, counted from 0. The opening and the closing have no block.
  Blocks marked :nav or :waiting are left out, and the run counts them.

  How :say differs from :show:
    a run time is read the way runners say it, 6:50 six fifty, 6:50.000 six fifty,
      7:01.97 seven oh one point nine seven, 0:51.70 fifty-one point seven seconds,
      1:03.10 one minute three point one seconds, 0:00 the start
    a version is read group by group, 1.0.1.2 one point oh point one point two
    a number is written out in words, a date as the day of its month, s after a number as
      seconds, and a sign as its word: percent, about, times, to, and, plus, minus, equals,
      slash, dot
    a parenthesis that holds only a link is left out, since it points at a source; every
      other link is read as its words
    any other parenthesis is the pause a voice makes for it, written as commas, and in the
      name of a column no pause at all, Time (s) time in seconds
    a cell that is only the link to a place in a video is said with at, 0:07 at seven seconds
    a word of publish/lexicon.edn is said the way the lexicon gives it
    a sentence opens with a capital, also where the post opens it with a number or with a
      name in small letters, since a voice reads on past a full stop before a small letter
  Anything a voice cannot say after all of that stops the run with the file and the line,
  so nothing reaches the audio as a guess.

  The contract is publish/Contract.smile and the prompt of this feature is
  publish/prompts/02 Spoken Script.smile. It runs as bb guide:script."
  (:require [babashka.fs :as fs]
            [clojure.string :as str]
            [guide.common :as common]))

(def limit
  "The most characters one utterance shows."
  280)

(def words-a-minute
  "The pace the estimate of the hours is made at."
  160)

(def ^:dynamic *lexicon-file*
  "The lexicon, publish/lexicon.edn. A test binds it to a lexicon of its own."
  (common/in-root "publish" "lexicon.edn"))

(def ^:private reader-files
  "The two files whose text decides how a post is spoken. A script is made again when the
  post, the lexicon or either of these has changed."
  [*file* (str (fs/path (fs/parent *file*) "common.clj"))])

(defn- stop
  "Ends the run with one sentence that names the file and the line."
  [{:keys [file line] :as where} sentence]
  (throw (ex-info (str (when file (str file (when line (str " line " line)) ": ")) sentence)
                  (assoc where :stop true))))

;; ---------------------------------------------------------------------------------------
;; Numbers as words

(def ^:private small-numbers
  ["zero" "one" "two" "three" "four" "five" "six" "seven" "eight" "nine" "ten" "eleven"
   "twelve" "thirteen" "fourteen" "fifteen" "sixteen" "seventeen" "eighteen" "nineteen"])

(def ^:private tens-names
  [nil nil "twenty" "thirty" "forty" "fifty" "sixty" "seventy" "eighty" "ninety"])

(defn- digit-words
  "The digits of a number said one by one, with oh for 0, so 7918 is seven nine one eight."
  [digits]
  (str/join " " (map #(if (= \0 %) "oh" (small-numbers (- (int %) (int \0)))) (str digits))))

(defn- below-hundred [n]
  (if (< n 20)
    (small-numbers n)
    (let [unit (rem n 10)]
      (str (tens-names (quot n 10)) (when (pos? unit) (str "-" (small-numbers unit)))))))

(defn- below-thousand [n]
  (if (< n 100)
    (below-hundred n)
    (let [left (rem n 100)]
      (str (small-numbers (quot n 100)) " hundred" (when (pos? left) (str " and " (below-hundred left)))))))

(defn cardinal
  "A whole number in words, the British way: 44 is forty-four, 1717 is one thousand seven
  hundred and seventeen and 20000 is twenty thousand."
  [n]
  (cond
    (neg? n)              (str "minus " (cardinal (- n)))
    (< n 1000)            (below-thousand n)
    (>= n 1000000000000)  (digit-words n)
    :else
    (let [[said left] (reduce (fn [[said left] [size size-name]]
                                (if (>= left size)
                                  [(conj said (str (below-thousand (quot left size)) " " size-name)) (rem left size)]
                                  [said left]))
                              [[] n]
                              [[1000000000 "billion"] [1000000 "million"] [1000 "thousand"]])]
      (str (str/join " " said)
           (cond (zero? left) ""
                 (< left 100) (str " and " (below-hundred left))
                 :else        (str " " (below-thousand left)))))))

(def ^:private ordinal-ends
  {"one" "first" "two" "second" "three" "third" "five" "fifth" "eight" "eighth" "nine" "ninth"
   "twelve" "twelfth"})

(defn ordinal
  "A place in a row in words: 1 is first, 22 is twenty-second and 44 is forty-fourth."
  [n]
  (let [[_ head last-word] (re-matches #"(.*?)([a-z]+)" (cardinal n))]
    (str head (or (ordinal-ends last-word)
                  (if (str/ends-with? last-word "y")
                    (str (subs last-word 0 (dec (count last-word))) "ieth")
                    (str last-word "th"))))))

(defn- year-words
  "A year the way it is said: 2026 is twenty twenty-six."
  [n]
  (let [century (quot n 100)
        left    (rem n 100)]
    (cond
      (and (zero? left) (zero? (rem century 10))) (cardinal n)
      (zero? left)                                (str (cardinal century) " hundred")
      (and (= 20 century) (< left 10))            (str "two thousand and " (cardinal left))
      (< left 10)                                 (str (cardinal century) " oh " (cardinal left))
      :else                                       (str (cardinal century) " " (cardinal left)))))

(defn- decimal-words
  "A number with a point: the whole part in words and each digit after the point alone."
  [whole fraction]
  (str (cardinal (parse-long (str/replace whole "," ""))) " point " (digit-words fraction)))

(defn- two-digits
  "The minutes or seconds inside a time: 07 is oh seven and 50 is fifty."
  [n]
  (cond (zero? n) "oh oh"
        (< n 10)  (str "oh " (cardinal n))
        :else     (cardinal n)))

(defn- time-words
  "A run time or a place in a video, the way runners say it. Zeros that end the part after
  the point are not said, so 6:50.000 is six fifty. A time under a minute is said in
  seconds, a whole number of minutes in minutes, and 0:00 is the start of a video. A split
  such as 1:03.10 is said with its minute, since one oh three point one beside another split
  in seconds is heard as more than a hundred of them."
  [hours minutes seconds fraction]
  (let [fraction (str/replace (str fraction) #"0+$" "")
        point    (when (seq fraction) (str " point " (digit-words fraction)))]
    (cond
      hours
      (str (cardinal hours) " " (two-digits minutes) " " (two-digits seconds) point)

      (and (zero? minutes) (zero? seconds) (nil? point))
      "the start"

      (and (= 1 minutes) (< seconds 10) point)
      (str "one minute " (cardinal seconds) point " seconds")

      (zero? minutes)
      (str (cardinal seconds) point (if (and (= 1 seconds) (nil? point)) " second" " seconds"))

      (and (zero? seconds) (nil? point))
      (str (cardinal minutes) (if (= 1 minutes) " minute" " minutes"))

      :else
      (str (cardinal minutes) " " (two-digits seconds) point))))

;; ---------------------------------------------------------------------------------------
;; The words of a line as a voice reads them

(def ^:private mark-open
  "Opens a number that counts a step, placed around it before the words are read."
  "\uE000")

(def ^:private mark-close "\uE001")

(def ^:private held-from
  "The first of the characters that stand in for words already said, code and words of the
  lexicon, while the rest of a line is read."
  0xE100)

(def ^:private held-class "\uE100-\uE8FF")

(def ^:private held-word (re-pattern (str "[" held-class "]")))
(def ^:private at-before-held (re-pattern (str "@(?=[" held-class "])")))
(def ^:private dot-inside-a-word (re-pattern (str "(?<=[\\p{L}\\d" held-class "])\\.(?=[\\p{L}\\d" held-class "])")))
(def ^:private counted-step (re-pattern (str "(\\s*)" mark-open "(\\d+)" mark-close "\\s*")))

(defn- rewrite
  "Replaces every match of a pattern with what f returns for it. f is given the groups of
  the match and the words before it."
  [text pattern f]
  (let [matcher (re-matcher pattern text)
        out     (StringBuilder.)]
    (loop [at 0]
      (if (.find matcher)
        (let [groups (re-groups matcher)]
          (.append out (subs text at (.start matcher)))
          (.append out (str (f (if (vector? groups) groups [groups]) (subs text 0 (.start matcher)))))
          (recur (.end matcher)))
        (str (.append out (subs text at)))))))

(def ^:private months
  {"January" "January", "February" "February", "March" "March", "April" "April", "May" "May",
   "June" "June", "July" "July", "August" "August", "September" "September", "October" "October",
   "November" "November", "December" "December", "Jan" "January", "Feb" "February", "Mar" "March",
   "Apr" "April", "Jun" "June", "Jul" "July", "Aug" "August", "Sep" "September", "Sept" "September",
   "Oct" "October", "Nov" "November", "Dec" "December"})

(def ^:private month-names
  ["January" "February" "March" "April" "May" "June" "July" "August" "September" "October"
   "November" "December"])

(def ^:private day-of-month
  (re-pattern (str "(?<![\\p{L}\\d.:,/-])(\\d{1,2}) ("
                   (str/join "|" (sort-by (comp - count) (keys months)))
                   ")(?!\\p{L})(?: ((?:19|20)\\d\\d)(?![\\d]))?")))

(defn- day-words
  "A day of a month, the third of November, with the year when one is given. The words
  before it decide whether it still needs its the."
  [day month year before]
  (str (when-not (re-find #"(?i)\bthe\s$" before) "the ")
       (ordinal day) " of " month
       (when year (str " " (year-words year)))))

(defn- dates
  "A date is said as the day of its month: 3 November 2026, 15 Sep 2026 and 2026-10-14. A
  date typed with strokes or dots, as 10/14/26 in a runner's note, is read number by number
  the way it was typed."
  [text]
  (-> text
      (rewrite #"(?<![\d-])(\d{4})-(\d{2})-(\d{2})(?![\d-])"
               (fn [[whole year month day] before]
                 (let [month (parse-long month) day (parse-long day)]
                   (if (and (<= 1 month 12) (<= 1 day 31))
                     (day-words day (month-names (dec month)) (parse-long year) before)
                     whole))))
      (rewrite day-of-month
               (fn [[whole day month year] before]
                 (let [day (parse-long day)]
                   (if (<= 1 day 31)
                     (day-words day (months month) (some-> year parse-long) before)
                     whole))))
      (rewrite #"(?<![\d/.])(\d{1,2})/(\d{1,2})/(\d{2})(?![\d/])"
               (fn [[whole month day year] _]
                 (let [month (parse-long month) day (parse-long day)]
                   (if (and (<= 1 month 12) (<= 1 day 31))
                     (str (cardinal month) " " (cardinal day) " " (cardinal (parse-long year)))
                     whole))))
      (rewrite #"(?<![\d.])(\d{1,2})\.(\d{1,2})\.((?:19|20)\d\d)(?![\d.])"
               (fn [[whole day month year] _]
                 (let [month (parse-long month) day (parse-long day)]
                   (if (and (<= 1 month 12) (<= 1 day 31))
                     (str (cardinal day) " " (cardinal month) " " (year-words (parse-long year)))
                     whole))))))

(defn- ranges
  "A range of numbers is read with to: 2-6 is 2 to 6, and so is a hyphen that stands
  between two numbers with a space on each side, and a dash between two numbers."
  [text]
  (-> text
      (str/replace #"(?<=\d)\s+-\s+(?=~?\d)" " to ")
      (str/replace #"(?<=\d)\s*[–—]\s*(?=~?\d)" " to ")
      (str/replace #"(?<![\p{L}\d.:,-])(\d{1,3})-(\d{1,3})(?![\p{L}\d.:-])" "$1 to $2")))

(defn- times
  "Minutes and seconds around a colon, with hours before them or a part after a point, are
  read as a time. Seconds of 60 or more make no time and are left for the rules after."
  [text]
  (-> text
      (rewrite #"(?<![\d.])(?<!\d:)(\d{1,2}):(\d{2}):(\d{2})(?:\.(\d+))?(?!\d|:\d)"
               (fn [[whole hours minutes seconds fraction] _]
                 (let [minutes (parse-long minutes) seconds (parse-long seconds)]
                   (if (and (< minutes 60) (< seconds 60))
                     (time-words (parse-long hours) minutes seconds fraction)
                     whole))))
      (rewrite #"(?<![\d.])(?<!\d:)(\d{1,3}):(\d{2})(?:\.(\d+))?(?!\d|:\d)"
               (fn [[whole minutes seconds fraction] _]
                 (let [seconds (parse-long seconds)]
                   (if (< seconds 60)
                     (time-words nil (parse-long minutes) seconds fraction)
                     whole))))
      ;; a time written with dots, as a runner types it: 7.40.84
      (rewrite #"(?<![\d.:])(\d{1,2})\.([0-5]\d)\.(\d{2})(?![\d.])"
               (fn [[_ minutes seconds fraction] _]
                 (time-words nil (parse-long minutes) (parse-long seconds) fraction)))))

(defn- versions
  "A version, three groups or more between dots, is read group by group with point between
  them and oh for a 0 after the first."
  [text]
  (rewrite text #"(?<![\d.])(\d+(?:\.\d+){2,})(\.x)?(?!\d)"
           (fn [[_ groups x] _]
             (str (str/join " point "
                            (map-indexed (fn [i group]
                                           (if (and (pos? i) (re-matches #"0+" group))
                                             (digit-words group)
                                             (cardinal (parse-long group))))
                                         (str/split groups #"\.")))
                  (when x " point x")))))

(defn- unit-words
  "The unit that follows a number, seconds for s and metres for m, one of them after 1."
  [unit one?]
  (str " " (case unit "s" "second" "m" "metre") (when-not one? "s")))

(defn- handle-words
  "A name that mixes letters and digits, said piece by piece: letters as they are, one or
  two digits as a number and a longer run digit by digit, so wes7918 is wes seven nine one
  eight and C11 is C eleven."
  [handle]
  (str/join " " (map (fn [piece]
                       (cond
                         (re-matches #"\p{L}+" piece)  piece
                         (or (> (count piece) 2)
                             (and (> (count piece) 1) (str/starts-with? piece "0"))) (digit-words piece)
                         :else                         (cardinal (parse-long piece))))
                     (re-seq #"\p{L}+|\d+" handle))))

(defn- numbers
  "Every number that is no date, time or version, written out in words, the one that is
  shaped most exactly first."
  [text]
  (-> text
      ;; a hyphen that stands before a number and after no word is a minus
      (str/replace #"(?<![\p{L}\d)\]\"'.:,+-])-(?=\d)" "minus ")
      ;; 1st, 2nd, 3rd
      (rewrite #"(?<![\p{L}\d])(\d{1,3})(?:st|nd|rd|th)(?![\p{L}\d])"
               (fn [[_ n] _] (ordinal (parse-long n))))
      ;; 20,000 and 1,234.5
      (rewrite #"(?<![\p{L}\d.,:])(\d{1,3}(?:,\d{3})+)(?:\.(\d+))?(?![\d])"
               (fn [[_ whole fraction] _]
                 (if fraction
                   (decimal-words whole fraction)
                   (cardinal (parse-long (str/replace whole "," ""))))))
      ;; 81.52 and 81.52 s
      (rewrite #"(?<![\p{L}\d.,:])(\d+)\.(\d+)(?!\d|\.\d)(?:\s?([sm])(?![\p{L}\d']))?"
               (fn [[_ whole fraction unit] _]
                 (str (decimal-words whole fraction) (when unit (unit-words unit false)))))
      ;; 8 s and 3s
      (rewrite #"(?<![\p{L}\d.,:])(\d+)\s?([sm])(?![\p{L}\d'])"
               (fn [[_ n unit] _]
                 (let [n (parse-long n)]
                   (str (cardinal n) (unit-words unit (= 1 n))))))
      ;; wes7918, PS5, C11, 2H
      (rewrite #"(?<![\p{L}\d])(?=[\p{L}\d]*\d)(?=[\p{L}\d]*\p{L})[\p{L}\d]+(?![\p{L}\d])"
               (fn [[handle] _] (handle-words handle)))
      ;; a year
      (rewrite #"(?<![\p{L}\d.,:])((?:19|20)\d\d)(?![\p{L}\d]|[.,:]\d)"
               (fn [[_ year] _] (year-words (parse-long year))))
      ;; 03, which is said digit by digit
      (rewrite #"(?<![\p{L}\d.,:])(0\d+)(?![\p{L}\d]|[.,:]\d)"
               (fn [[_ digits] _] (digit-words digits)))
      ;; every other whole number
      (rewrite #"(?<![\p{L}\d])(\d+)(?![\p{L}\d])"
               (fn [[_ n] _] (cardinal (parse-long n))))))

(defn- signs
  "Signs are read as words."
  [text]
  (-> text
      (str/replace #"\s:[)(]" "")                       ; a smiling face is not read
      (str/replace #"\+-|±" " plus or minus ")
      (str/replace "−" " minus ")
      (str/replace "+" " plus ")
      (str/replace "=" " equals ")
      (str/replace "~" " about ")
      (str/replace "&" " and ")
      (str/replace "×" " times ")
      (str/replace "→" " to ")
      (str/replace "%" " percent")
      (str/replace "#" " number ")
      (str/replace "σ" " sigma ")
      (str/replace #"\s+-+\s+|\s*[–—]\s*" ", ")         ; a dash between words is a pause
      (str/replace "/" " slash ")
      (str/replace "_" " ")
      (str/replace #"[\[\]]" "")))

(defn- short-forms
  "Short forms of plain English are said in full."
  [text]
  (-> text
      (str/replace #"(?<![\p{L}\d])Dr\.(?=\s)" "Doctor")
      (str/replace #"(?<![\p{L}\d])e\.g\.(?![\p{L}\d])" "for example")
      (str/replace #"(?<![\p{L}\d])i\.e\.(?![\p{L}\d])" "that is")
      (str/replace #"(?<![\p{L}\d])etc\.(?![\p{L}\d])" "et cetera")
      (str/replace #"(?<![\p{L}\d])vs\.?(?![\p{L}\d])" "versus")
      (str/replace #"(?<![\p{L}\d])fps(?![\p{L}\d])" "frames per second")
      ;; s that stands alone is seconds, as in Time (s)
      (str/replace #"(?<![\p{L}\d'])s(?![\p{L}\d'])" "seconds")))

(defn- dots
  "A dot inside a word is said, as in speedrun.com, and three dots are a pause."
  [text]
  (-> text
      (str/replace dot-inside-a-word " dot ")
      (str/replace #"(?<![\p{L}\d.!?\"')])\.(?=\p{L})" "dot ")
      ;; dots that follow the end of a sentence only mark words left out
      (str/replace #"([.?!][\"')]*)\s+(?:…|\.{2,})" "$1")
      (rewrite #"\s*(?:…|\.{2,})(\s*)(.?)"
               (fn [[_ space after] _]
                 (cond
                   (= "" after)                         "."
                   (re-matches #"[\"')]" after)         (str "." after)
                   (re-matches #"\p{Lu}" after)         (str ". " after)
                   :else                                (str ", " after))))))

(defn- tidy
  "What is left to put right once every word is said: a parenthesis becomes the pause a
  voice makes for it, spaces and stops are set straight after words were taken out or put
  in, and a sentence that opens with a small letter opens with a capital, since a voice
  takes a full stop before a small letter for the dot of a short form and reads on."
  [text]
  (-> text
      (str/replace #"[“”]" "\"")
      (str/replace #"[‘’]" "'")
      (str/replace #"\s+" " ")
      (str/replace #"(?<=[\p{L}\"'])\s+\(\s*(?=[^\s)])" ", ")
      (str/replace "(" "")
      (str/replace #"\)(?=\s+[\p{L}\"])" ",")
      (str/replace ")" "")
      (str/replace #"\s+([,.;:?!])" "$1")
      (str/replace #"([.?!])([\"']+)\." "$1$2")
      (str/replace #"([?!])\." "$1")
      (str/replace #",\s*([,.;:?!])" "$1")
      (str/replace #"\s+" " ")
      (str/replace #"^[\s,;:]+" "")
      (str/replace #"(?<=\.\s)\p{Ll}" str/upper-case)
      str/trim))

(def ^:private unsayable
  "What a voice has no way to say: anything but a Latin letter, a space and plain punctuation."
  #"[^\p{IsLatin} .,;:?!'\"-]")

(defn- hold!
  "Keeps words that are already said and returns the one character that stands in for them."
  [held said]
  (let [stand-in (str (char (+ held-from (count @held))))]
    (swap! held conj said)
    stand-in))

(def ^:private whole-words
  "The words of a lexicon, longest first, each as the pattern that finds it standing whole
  and how it is said."
  (memoize
   (fn [lexicon]
     (mapv (fn [[written said]]
             [(re-pattern (str "(?<![\\p{L}\\d])" (java.util.regex.Pattern/quote written) "(?![\\p{L}\\d])")) said])
           (sort-by (juxt (comp - count key) key) lexicon)))))

(defn- with-lexicon
  "Puts a stand-in for every word of the lexicon, longest word first, so no later rule
  changes what the lexicon says."
  [text lexicon held]
  (reduce (fn [text [pattern said]]
            (str/replace text pattern (fn [_] (hold! held said))))
          text
          (whole-words lexicon)))

(defn- mentions
  "The @ before a name is a mark and is not read."
  [text]
  (-> text
      (rewrite #"@(\p{L}[\p{L}\d]*(?:[._-][\p{L}\d]+)*)"
               (fn [[_ handle] _]
                 (str/join " " (map (fn [piece]
                                      (case piece
                                        "." "dot"
                                        "_" ""
                                        "-" "-"
                                        (if (re-find #"\d" piece) (handle-words piece) piece)))
                                    (re-seq #"[\p{L}\d]+|[._-]" handle)))))
      (str/replace at-before-held "")))

(defn- counted-steps
  "A number that counts a step is said with a pause after it, and with one before it when
  it stands in the middle of a line: 1.Windstep 2. Jump is one, Windstep; two, Jump."
  [text]
  (rewrite text counted-step
           (fn [[_ space n] before]
             (str (cond (str/blank? before)                             ""
                        (re-find #"[\p{L}\d)\]]$" before)               "; "
                        (and (= "" space) (re-find #"[\"(]$" before))   ""
                        :else                                           " ")
                  (cardinal (parse-long n)) ", "))))

(defn- read-words
  "The rules, in the one order they are applied."
  [text lexicon held]
  (-> text
      (str/replace "\u00A0" " ")
      (with-lexicon lexicon held)
      counted-steps
      mentions
      dates
      ranges
      times
      versions
      numbers
      signs
      short-forms
      dots))

(defn- release
  "Puts the held words back in place of their stand-ins."
  [text held]
  (str/replace text held-word #(@held (- (int (first %)) held-from))))

(defn- sayable!
  "The words, when a voice can say them all. Otherwise the run stops and names the sign."
  [said shown where]
  (when-let [sign (re-find unsayable said)]
    (stop where (str "a voice has no word for " (pr-str sign) " in " (pr-str shown) ", which so far reads " (pr-str said)
                     "; guide.script needs a rule for it, or publish/lexicon.edn the word that holds it")))
  said)

(defn- capital-first
  "Raises the first letter of what is said when the shown words begin with a number or a
  sign, so 6:50 vs 7:01 is said Six fifty versus seven oh one."
  [said shown]
  (if (and (seq said) (re-find #"^[\d#~±+−]" shown))
    (str (str/upper-case (subs said 0 1)) (subs said 1))
    said))

(declare say)

;; ---------------------------------------------------------------------------------------
;; Code: keys, files and identifiers

(defn- spelled
  "Letters and digits said one by one."
  [word]
  (str/join " " (map #(if (Character/isDigit ^char %) (digit-words %) (str/upper-case (str %))) word)))

(defn- file-words
  "A file or a folder said the way it is read out: docs/runpath.md is docs slash runpath
  dot M D. A piece with no vowel in it is spelled."
  [file]
  (str/join " " (keep (fn [piece]
                        (cond
                          (= "/" piece)                    "slash"
                          (= "." piece)                    "dot"
                          (re-matches #"[-_]" piece)       nil
                          (re-matches #"\d+" piece)        (cardinal (parse-long piece))
                          (re-find #"\d" piece)            (spelled piece)
                          (re-find #"(?i)[aeiouy]" piece)  piece
                          :else                            (spelled piece)))
                      (re-seq #"[/._-]|[^/._-]+" file))))

(defn- camel-words
  "A name written in one piece with capitals inside, as words: statusPrior is status Prior."
  [word]
  (str/replace word #"(?<=\p{Ll})(?=\p{Lu})" " "))

(defn- say-code
  "What stands between code marks as a voice reads it: a key by its name, a number as a
  number, a file piece by piece and an identifier letter by letter."
  [code lexicon where]
  (cond
    (contains? lexicon code)                               (lexicon code)
    (re-matches #"\d+" code)                               (cardinal (parse-long code))
    (re-matches #"\p{L}+" code)                            (camel-words code)
    (and (re-matches #"[\p{L}\d]+" code) (re-find #"\d" code)) (spelled code)
    (re-matches #"[\p{L}\d/._-]+" code)                    (file-words code)
    :else                                                  (say code lexicon where)))

;; ---------------------------------------------------------------------------------------
;; A line: the words of a paragraph, a heading, a quotation, a list item or a table cell

(defn- unescape [s]
  (-> s
      (str/replace "&lt;" "<")
      (str/replace "&gt;" ">")
      (str/replace "&quot;" "\"")
      (str/replace "&#39;" "'")
      (str/replace "&amp;" "&")))

(defn- pieces
  "The words of one line of the manifest's HTML, each piece with what marks it: :code,
  :link for the words of a link, and :name for a name, which the posts write bold italic."
  [html where]
  (loop [found (re-seq #"<(/?)([a-z0-9]+)(?: href=\"[^\"]*\")?>|([^<]+)|(<)" html)
         marks {"strong" 0 "em" 0 "code" 0 "a" 0}
         out   []]
    (if-let [[whole closing tag words stray] (first found)]
      (cond
        stray
        (stop where "a < that opens no tag inside a line of the manifest")

        words
        (recur (rest found) marks
               (conj out (cond-> {:s (unescape words)}
                           (pos? (marks "code"))                             (assoc :code true)
                           (pos? (marks "a"))                                (assoc :link true)
                           (and (pos? (marks "strong")) (pos? (marks "em"))) (assoc :name true))))

        (contains? marks tag)
        (recur (rest found) (update marks tag (if (= "/" closing) dec inc)) out)

        :else
        (stop where (str "the tag " whole " inside a line; the manifest writes strong, em, code and a alone")))
      out)))

(defn- merged
  "Runs that stand side by side and are of one class, as one run. Empty runs go, and an
  aside stays a run of its own, and so does a run that is said with other words."
  [runs]
  (reduce (fn [out {:keys [s class] :as run}]
            (cond
              (= "" s)                                               out
              (and (not (#{:aside :said} class)) (= class (:class (peek out)))) (update-in out [(dec (count out)) :s] str s)
              :else                                                  (conj out run)))
          []
          runs))

(defn- with-asides
  "Marks each parenthesis that holds only a link as an aside, together with the space
  before it. An aside is shown and is not said."
  [runs]
  (loop [runs (vec runs), i 1]
    (if (>= i (dec (count runs)))
      runs
      (let [before (runs (dec i)) link (runs i) after (runs (inc i))
            opens  (when (= :words (:class before)) (re-find #"\s*\($" (:s before)))]
        (if (and (= :link (:class link)) opens
                 (= :words (:class after)) (str/starts-with? (:s after) ")"))
          (recur (-> runs
                     (assoc-in [(dec i) :s] (subs (:s before) 0 (- (count (:s before)) (count opens))))
                     (assoc i {:s (str opens (:s link) ")") :class :aside :words (:s link)})
                     (assoc-in [(inc i) :s] (subs (:s after) 1)))
                 (+ i 2))
          (recur runs (inc i)))))))

(defn- steps
  "The numbers in shown words that count a step, each as [from to number]. A number with
  a dot that opens the line counts one, as 1. Dragontail Vines does, and so do numbers
  inside the line that count on from 1, as 1.Windstep 2. Jump Attack 3. Q do."
  [shown]
  (let [opening (when-let [[whole n] (re-find #"^(\d{1,2})\.(?=\s|\p{L})" shown)]
                  [0 (count whole) (parse-long n)])
        matcher (re-matcher #"(?<![^\s\"(])(\d{1,2})\.(?=\s?[\p{L}\[])" shown)
        inside  (loop [found []]
                  (if (.find matcher)
                    (recur (conj found [(.start matcher) (.end matcher) (parse-long (.group matcher 1))]))
                    found))]
    (loop [todo (remove #(zero? (first %)) inside)
           run  (if opening [opening] [])
           out  []]
      (let [counted (fn [run] (if (or (>= (count run) 2) (and (seq run) (zero? (ffirst run)))) (into out run) out))]
        (if-let [[_ _ n :as step] (first todo)]
          (cond
            (and (seq run) (= n (inc (last (peek run))))) (recur (rest todo) (conj run step) out)
            (= 1 n)                                       (recur (rest todo) [step] (counted run))
            :else                                         (recur (rest todo) [] (counted run)))
          (counted run))))))

(defn- as-line
  "A line from its runs: what it shows, its runs, the places of its names, the words of its
  asides and the numbers in it that count a step."
  [runs names]
  (let [runs  (merged runs)
        shown (apply str (map :s runs))]
    {:show   shown
     :runs   runs
     :names  (vec names)
     :asides (vec (keep :words runs))
     ;; code and asides are blanked out, so no number inside them counts a step
     :steps  (steps (apply str (map #(if (contains? #{:words :link} (:class %))
                                       (:s %)
                                       (apply str (repeat (count (:s %)) "\u0000")))
                                    runs)))}))

(defn text-line
  "A line of plain words."
  [text]
  (as-line [{:s (str text) :class :words}] []))

(defn line-of
  "A line from the HTML of a paragraph, a heading, a quotation, a list item or a table
  cell, with its wrapping tags already taken off. where is {:file :line}."
  [html where]
  (let [found (pieces html where)
        names (loop [todo found, at 0, out []]
                (if-let [{:keys [s name]} (first todo)]
                  (recur (rest todo) (+ at (count s)) (if name (conj out [at (+ at (count s))]) out))
                  out))]
    (as-line (with-asides (merged (map (fn [{:keys [s code link]}]
                                         {:s s :class (cond code :code link :link :else :words)})
                                       found)))
             names)))

(defn join-lines
  "Several lines as one, in order."
  [lines]
  (loop [todo lines, at 0, runs [], names [], asides [], counted []]
    (if-let [line (first todo)]
      (let [move (fn [[from to & more]] (into [(+ at from) (+ at to)] more))]
        (recur (rest todo)
               (+ at (count (:show line)))
               (into runs (:runs line))
               (into names (map move (:names line)))
               (into asides (:asides line))
               (into counted (map move (:steps line)))))
      {:show   (apply str (map :s runs))
       :runs   (merged (map #(if (= :link (:class %)) (assoc % :class :words) %) runs))
       :names  names
       :asides asides
       :steps  counted})))

(defn- classes
  "The class of the run each character of a line stands in. The words of a link that is no
  aside are ordinary words."
  [line]
  (vec (mapcat (fn [{:keys [s class]}] (repeat (count s) (if (= :link class) :words class))) (:runs line))))

(defn- say-part
  "The characters from..to of a line as a voice reads them."
  [line from to lexicon where]
  (let [held   (atom [])
        source (StringBuilder.)]
    (when (re-find #"[\uE000-\uF8FF]" (:show line))
      (stop where (str "a character of the private use area in " (pr-str (:show line))
                       ", which this stage keeps for its own marks while it reads a line")))
    (loop [runs (:runs line), at 0]
      (when-let [{:keys [s class]} (first runs)]
        (let [end (+ at (count s))
              a   (max at from)
              b   (min end to)]
          (when (< a b)
            (case class
              :aside nil
              :said  (.append source (:as (first runs)))
              :code  (.append source (hold! held (say-code (subs s (- a at) (- b at)) lexicon where)))
              (.append source
                       (reduce (fn [words [step-from step-to n]]
                                 (if (and (<= a step-from) (<= step-to b))
                                   (str (subs words 0 (- step-from a)) mark-open n mark-close (subs words (- step-to a)))
                                   words))
                               (subs s (- a at) (- b at))
                               (reverse (sort-by first (:steps line)))))))
          (recur (rest runs) end))))
    (let [shown (str/trim (subs (:show line) from to))]
      (-> (read-words (str source) lexicon held)
          (release held)
          tidy
          (sayable! shown where)
          (capital-first shown)))))

(defn say
  "Plain words as a voice reads them. lexicon maps a written word to how it is said, and
  where, {:file :line}, is named when the words hold something a voice cannot say."
  ([text] (say text {}))
  ([text lexicon] (say text lexicon nil))
  ([text lexicon where]
   (let [line (text-line text)]
     (say-part line 0 (count (:show line)) lexicon where))))

;; ---------------------------------------------------------------------------------------
;; Cutting a line into utterances

(def ^:private short-words
  "Words whose closing dot ends no sentence."
  #{"Dr" "Mr" "Mrs" "Ms" "St" "vs" "etc" "e.g" "i.e" "Est" "approx" "cf"})

(defn- sentence-starts
  "The places in a line where a new sentence starts. A sentence ends at a full stop, a
  question mark or an exclamation mark, with any quotation mark or bracket that closes
  after it, when the next word opens a sentence. The dot of a short form or of a number
  that counts a step ends none, and an aside stays with the sentence before it."
  [{:keys [show runs] :as line} class-at]
  (let [n       (count show)
        counted (set (map #(dec (second %)) (:steps line)))
        matcher (re-matcher #"([.?!…]+)([\"')\]]*)(\s+)" show)
        ends?   (fn [stop-at closers next-char]
                  (let [mark       (subs show stop-at (inc stop-at))
                        one-dot?   (and (= "." mark)
                                        (not= \. (get show (dec stop-at)))
                                        (not= \. (get show (inc stop-at))))
                        short?     (short-words (second (re-find #"([\p{L}.]+)$" (subs show 0 stop-at))))]
                    (cond
                      (counted stop-at)                          false
                      (and one-dot? (= "" closers) short?)       false
                      (Character/isUpperCase ^char next-char)    true
                      (Character/isDigit ^char next-char)        true
                      (contains? #{\" \(} next-char)             true
                      (Character/isLowerCase ^char next-char)    (and one-dot? (= "" closers))
                      :else                                      false)))
        plain   (loop [found []]
                  (if (.find matcher)
                    (let [at      (.end matcher)
                          stop-at (dec (.end matcher 1))]
                      (recur (if (and (< at n)
                                      (= :words (class-at stop-at))
                                      (not= :aside (class-at at))
                                      (ends? stop-at (.group matcher 2) (.charAt show at)))
                               (conj found at)
                               found)))
                    found))
        ;; after an aside that follows the end of a sentence, the next sentence starts
        after   (loop [runs runs, at 0, found []]
                  (if-let [{:keys [s class]} (first runs)]
                    (let [end   (+ at (count s))
                          space (re-find #"^\s+" (subs show end))
                          start (+ end (count space))]
                      (recur (rest runs) end
                             (if (and (= :aside class) space (< start n)
                                      (re-find #"[.?!…][\"')\]]*$" (subs show 0 at))
                                      (or (Character/isUpperCase (.charAt show start)) (= \" (.charAt show start))))
                               (conj found start)
                               found)))
                    found))]
    (sort (distinct (concat plain after)))))

(defn- starts-after
  "The places right after each match of a pattern, where the match lies in ordinary words
  and what follows is no aside."
  [show class-at pattern]
  (let [matcher (re-matcher pattern show)
        n       (count show)]
    (loop [found []]
      (if (.find matcher)
        (let [at (.end matcher)]
          (recur (if (and (< at n) (= :words (class-at (.start matcher))) (not= :aside (class-at at))
                          (or (not= :code (class-at at)) (not= :code (class-at (dec at)))))
                   (conj found at)
                   found)))
        found))))

(defn- shown-length [show from to]
  (count (str/trim (subs show from to))))

(defn- units
  "A line as pieces of at most the limit, each with the kind of place it starts at: 0 a
  place the line itself names, 1 a sentence, 2 a sentence inside a quotation, 3 a clause
  after ; or :, 4 after a comma, 5 any word. A piece is cut finer only when it is too long."
  [{:keys [show cuts] :as line}]
  (let [class-at  (classes line)
        quoted?   (fn [at] (odd? (count (filter #{\"} (subs show 0 at)))))
        sentences (sentence-starts line class-at)
        places    [(sort (or cuts []))
                   (remove quoted? sentences)
                   (filter quoted? sentences)
                   (starts-after show class-at #"[;:]\s+")
                   (starts-after show class-at #",\s+")
                   (starts-after show class-at #"\s+")]
        finer    (fn [pieces tier at-places]
                   (mapcat (fn [{:keys [from to] :as piece}]
                             (if (<= (shown-length show from to) limit)
                               [piece]
                               (let [inside (filter #(< from % to) at-places)
                                     edges  (concat [from] inside [to])]
                                 (map (fn [[a b] i] {:from a :to b :tier (if (zero? i) (:tier piece) tier)})
                                      (partition 2 1 edges) (range)))))
                           pieces))
        cut      (reduce (fn [pieces [tier at-places]] (finer pieces tier at-places))
                         [{:from 0 :to (count show) :tier 0}]
                         (map-indexed vector places))]
    ;; a word longer than the limit, which no post holds, is cut where the limit falls
    (vec (mapcat (fn [{:keys [from to tier] :as piece}]
                   (if (<= (shown-length show from to) limit)
                     [piece]
                     (map-indexed (fn [i a] {:from a :to (min to (+ a limit)) :tier (if (zero? i) tier 6)})
                                  (range from to limit))))
                 cut))))

(defn parts
  "Where a line is cut into utterances, as [from to] pairs. It is the fewest parts of at
  most the limit that end where sentences end, and among those the most even."
  [line]
  (let [show  (:show line)
        units (units line)
        n     (count units)
        best  (reduce (fn [best i]
                        (let [from (:from (units i))]
                          (assoc best i
                                 (first (sort-by :cost
                                                 (for [j (range i n)
                                                       :let [to     (:to (units j))
                                                             length (shown-length show from to)]
                                                       :while (or (= j i) (<= length limit))
                                                       :let [after (best (inc j))]]
                                                   {:cost  (mapv + [1 (if (< (inc j) n) (:tier (units (inc j))) 0) (* length length)]
                                                                 (:cost after))
                                                    :parts (cons [from to] (:parts after))}))))))
                      {n {:cost [0 0 0] :parts nil}}
                      (range (dec n) -1 -1))]
    (vec (remove (fn [[from to]] (str/blank? (subs show from to))) (:parts (best 0))))))

(defn spoken
  "A line as its utterances, each {:show :say}."
  [line lexicon where]
  (mapv (fn [[from to]]
          (let [shown (str/trim (subs (:show line) from to))
                said  (say-part line from to lexicon where)]
            (when (str/blank? said)
              (stop where (str "a voice is left with nothing to say for " (pr-str shown) ", which holds only a link to a source")))
            {:show shown :say said}))
        (parts line)))

;; ---------------------------------------------------------------------------------------
;; The blocks of a post

(defn- inner
  "The HTML inside the tags that wrap a paragraph, a heading or a quotation."
  [block where]
  (or (second (re-matches (case (:kind block)
                            :paragraph #"(?s)<p>(.*)</p>"
                            :heading   #"(?s)<h2>(.*)</h2>"
                            :quote     #"(?s)<blockquote>\s*<p>(.*)</p>\s*</blockquote>")
                          (:html block)))
      (stop where (str "a " (name (:kind block)) " whose HTML is not wrapped the way the manifest wraps one"))))

(defn- block-line
  "The line of a paragraph, a heading or a quotation, which shows the block's own words."
  [block where]
  (let [line (line-of (inner block where) where)]
    (when (not= (:show line) (:text block))
      (stop where "a block whose HTML holds other words than its text"))
    line))

(defn- ends-sentence? [shown]
  (boolean (re-find #"[.?!][\"')]*$" shown)))

(defn- who-said
  "Who said a quotation, as the post names them: the name in the sentence that leads into
  it, when the block before ends with a colon and that sentence holds a name, and otherwise
  the words of the link to its source that closes the quotation."
  [quote-line before where]
  (or (when (and (= :paragraph (:kind before)) (not (:nav before)) (not (:waiting before))
                 (str/ends-with? (:text before) ":"))
        (let [lead  (block-line before where)
              start (or (last (sentence-starts lead (classes lead))) 0)]
          (some (fn [[from to]]
                  (when (>= from start)
                    (str/replace (subs (:show lead) from to) #"['’]s$" "")))
                (:names lead))))
      (when (re-find #"\)[.]?$" (:show quote-line))
        (last (:asides quote-line)))))

(defn- column-name
  "The name of a column, said without a pause inside it, since a pause between two names is
  what tells them apart. Time (s) is said Time in seconds and Dotxy (PS5) is said Dotxy PS five."
  [line]
  (update line :runs
          (fn [runs]
            (vec (mapcat (fn [{:keys [s class] :as run}]
                           (if (= :words class)
                             (for [piece (re-seq #"\s*\(s\)|[()]|(?:(?!\s*\(s\))[^()])+" s)]
                               (cond (str/ends-with? piece "(s)") {:s piece :class :said :as " in seconds"}
                                     (#{"(" ")"} piece)           {:s piece :class :said :as ""}
                                     :else                        {:s piece :class :words}))
                             [run]))
                         runs)))))

(defn- place-in-a-video
  "A cell that is only the link to a time, 0:07, is the place where a clip starts and is said
  at seven seconds, so it is not heard as a length. Any other cell is left as it is."
  [line]
  (let [[{:keys [s class]} & more] (:runs line)]
    (if (and (= :link class) (empty? more) (re-matches #"(?:\d+:)?\d{1,2}:\d\d" s))
      (assoc line :runs [{:s s :class :said :as (str "at " s)}])
      line)))

(defn- row-line
  "One row of a table as the sentence a voice reads, which names each column before its
  value. An empty cell is passed over. The line knows where each cell lies in it, under
  :cells, and the places between two columns, where it is cut first, under :cuts."
  [header row]
  (let [pairs (remove (fn [[_ value]] (str/blank? (:show value))) (map vector header row))]
    (loop [todo pairs, lines [], cuts [], cells [], at 0]
      (if-let [[column value] (first todo)]
        (let [last?  (empty? (rest todo))
              closer (cond (and last? (ends-sentence? (:show value))) ""
                           last?                                      "."
                           (ends-sentence? (:show value))             " "
                           :else                                      "; ")
              ;; a column with no name gives its value alone
              named  (if (str/blank? (:show column)) [] [column (text-line ": ")])
              pair   (into named [value (text-line closer)])
              from   (+ at (reduce + (map (comp count :show) named)))
              length (reduce + (map (comp count :show) pair))]
          (recur (rest todo)
                 (into lines pair)
                 (if last? cuts (conj cuts (+ at length)))
                 (conj cells [from (+ from (count (:show value)))])
                 (+ at length)))
        (assoc (join-lines lines) :cuts cuts :cells cells)))))

(defn- columns-line
  "The sentence a voice reads to say what the columns of a table are. The line knows where
  each name of a column lies in it, under :cells."
  [header]
  (let [header (remove (comp str/blank? :show) header)
        n      (count header)
        opens  (if (= 1 n) "The column is " "The columns are ")]
    (loop [todo (map vector (range) header), lines [(text-line opens)], cells [], at (count opens)]
      (if-let [[i column] (first todo)]
        (let [joiner (cond (= i (dec n)) "."
                           (= i (- n 2)) " and "
                           :else         ", ")
              to     (+ at (count (:show column)))]
          (recur (rest todo) (into lines [column (text-line joiner)]) (conj cells [at to]) (+ to (count joiner))))
        (assoc (join-lines lines) :cells cells)))))

(defn- cells-shown
  "What a part of a table line shows: the words of the cells that lie in it, as the post
  wrote them, with a middle dot between two cells."
  [line [from to]]
  (str/join " · " (keep (fn [[cell-from cell-to]]
                          (let [a (max from cell-from)
                                b (min to cell-to)]
                            (when (< a b)
                              (not-empty (str/trim (subs (:show line) a b))))))
                        (:cells line))))

(defn- table-spoken
  "A line of a table as its utterances. Each shows the words of its cells and says the
  sentence around them. A part that holds no word of a cell, which a cut right after the
  name of a column would leave, goes with the part after it. closes? is true for a row, whose
  sentence gets a full stop where it was cut between two columns."
  [line closes? lexicon where]
  (let [joined (reduce (fn [out [from to :as part]]
                         (if (and (seq out) (str/blank? (cells-shown line (peek out))))
                           (conj (pop out) [(first (peek out)) to])
                           (conj out part)))
                       []
                       (parts line))
        joined (if (and (> (count joined) 1) (str/blank? (cells-shown line (peek joined))))
                 (conj (pop (pop joined)) [(first (peek (pop joined))) (second (peek joined))])
                 joined)]
    (mapv (fn [[from to :as part]]
            {:show (cells-shown line part)
             :say  (cond-> (say-part line from to lexicon where)
                     closes? (str/replace #";$" "."))})
          joined)))

(defn block-utterances
  "The utterances of one block, without their :id. before is the block that stands before
  it in the post, and where names the post's file."
  [block before lexicon where]
  (let [where (assoc where :line (:line block))
        base  {:block (:id block) :kind (:kind block)}
        cell  (fn [{:keys [html]}] (line-of html where))]
    (case (:kind block)
      (:heading :paragraph)
      (mapv #(merge base %) (spoken (block-line block where) lexicon where))

      :quote
      (let [line (block-line block where)
            who  (who-said line before where)
            said (spoken line lexicon where)]
        (vec (map-indexed (fn [i utterance]
                            (cond-> (merge base utterance)
                              who                 (assoc :who who)
                              (and who (zero? i)) (update :say #(str (say who lexicon where) ": " %))))
                          said)))

      :list
      (vec (mapcat (fn [i item]
                     (let [line (cell item)]
                       (when (not= (:show line) (:text item))
                         (stop where "a list item whose HTML holds other words than its text"))
                       (map #(merge base {:item i} %)
                            (spoken (if (:ordered block)
                                      (join-lines [(assoc (text-line (str (inc i) ". "))
                                                          :steps [[0 (inc (count (str (inc i)))) (inc i)]])
                                                   line])
                                      line)
                                    lexicon where))))
                   (range) (:items block)))

      :table
      (let [header (mapv (comp column-name cell) (:header block))]
        (into (mapv #(merge base %) (table-spoken (columns-line header) false lexicon where))
              (mapcat (fn [i row]
                        (map #(merge base {:row i} %)
                             (table-spoken (row-line header (mapv (comp place-in-a-video cell) row)) true lexicon where)))
                      (range) (:rows block))))

      (stop where (str "a block of kind " (pr-str (:kind block)) ", which the posts do not hold and this stage has no way to read aloud")))))

;; ---------------------------------------------------------------------------------------
;; One post

(defn- sentence
  "Words closed with a full stop, unless they already end a sentence."
  [words]
  (if (ends-sentence? words) words (str words ".")))

(defn opening-words
  "What the first utterance of a post shows: its title, the series and the author as the
  manifest names him."
  [site post]
  (str (sentence (:title post)) " From the series " (:series site) ", by " (:author site) "."))

(defn closing-words
  "What the last utterance of a post shows: the next post by its title, or the series hub
  after the last post, and where the guide is read, heard and watched."
  [site next-post hub]
  (str (if next-post
         (str "Next in the series: " (sentence (:title next-post)))
         (str "This is the last post of the series. The series hub is: " (sentence (:title hub))))
       " The whole guide can be read, heard and watched on the " (:name site) " site."))

(defn- one-utterance
  "The opening or the closing, which is one utterance and so has to fit in one."
  [kind words lexicon where]
  (when (> (count words) limit)
    (stop where (str "the " (name kind) " words are " (count words) " characters, " words
                     ", where one utterance shows at most " limit)))
  {:block nil :kind kind :show words :say (say words lexicon where)})

(defn left-out?
  "True for a block the script leaves out: the series navigation, which repeats what the
  closing says, and a block that waits for its words."
  [block]
  (boolean (or (:nav block) (:waiting block))))

(defn script-of
  "The script of one post of a manifest, {:slug :utterances}."
  [manifest post lexicon]
  (let [site   (:site manifest)
        where  {:file (:source post)}
        blocks (:blocks post)
        after  (when (:next post)
                 (or (common/post-of manifest (:next post))
                     (stop where (str "the post after this one is " (pr-str (:next post)) ", which is no post of the manifest"))))
        hub    (or (common/post-of manifest (:hub site))
                   (stop where (str "the series hub is " (pr-str (:hub site)) ", which is no post of the manifest")))
        body   (mapcat (fn [before block]
                         (when-not (left-out? block)
                           (block-utterances block before lexicon where)))
                       (cons nil blocks) blocks)
        all    (concat [(one-utterance :opening (opening-words site post) lexicon where)]
                       body
                       [(one-utterance :closing (closing-words site after hub) lexicon where)])]
    {:slug       (:slug post)
     :utterances (vec (map-indexed (fn [i utterance] (assoc utterance :id (format "u%03d" (inc i)))) all))}))

;; ---------------------------------------------------------------------------------------
;; The lexicon

(defn read-lexicon
  "The lexicon in a file, a map from a written word to how it is said, and an empty map
  when there is no file. A word is matched whole and with its capitals as written. What it
  is said as holds only letters, spaces, hyphens and apostrophes."
  [file]
  (let [held  (or (common/read-edn file) {})
        where {:file (str file)}]
    (when-not (and (map? held) (every? string? (keys held)) (every? string? (vals held)))
      (stop where "the lexicon is a map from a written word to how it is said, both as text"))
    (doseq [[written said] held]
      (when (or (str/blank? written) (not= written (str/trim written)))
        (stop where (str "the lexicon holds the word " (pr-str written) ", which is empty or has a space at an end")))
      (when (or (str/blank? said) (re-find #"[^\p{IsLatin} '-]" said))
        (stop where (str "the lexicon says " (pr-str written) " as " (pr-str said)
                         ", where a word is said in letters, spaces, hyphens and apostrophes alone"))))
    held))

(defn lexicon
  "The lexicon of the guide, publish/lexicon.edn, with the words of the edition."
  []
  (merge (read-lexicon *lexicon-file*) (:says common/edition)))

;; ---------------------------------------------------------------------------------------
;; The whole series

(defn count-words
  "The number of words a voice says in a text."
  [text]
  (count (re-seq #"\p{L}[\p{L}'-]*" (str text))))

(defn tally
  "The numbers bb guide:script prints, counted from a manifest and its scripts."
  [manifest scripts]
  (let [utterances (mapcat :utterances scripts)
        words      (reduce + (map (comp count-words :say) utterances))
        blocks     (mapcat :blocks (:posts manifest))]
    {:posts      (count scripts)
     :utterances (count utterances)
     :kinds      (into {} (map (fn [kind] [kind (count (filter #(= kind (:kind %)) utterances))])
                               [:opening :heading :paragraph :list :table :quote :closing]))
     :words      words
     :hours      (/ words (* 60.0 words-a-minute))
     :longest    (reduce max 0 (map (comp count :show) utterances))
     :nav        (count (filter :nav blocks))
     :waiting    (vec (for [post (:posts manifest)
                            :let [n (count (filter #(and (:waiting %) (not (:nav %))) (:blocks post)))]
                            :when (pos? n)]
                        {:n (:n post) :slug (:slug post) :blocks n}))}))

(defn- inputs
  "Everything the script of one post is made from, apart from the code and the lexicon."
  [manifest post]
  [(select-keys (:site manifest) [:name :series :author :hub])
   post
   (:title (some->> (:next post) (common/post-of manifest)))
   (:title (common/post-of manifest (:hub (:site manifest))))])

(defn make!
  "The stage. Makes the script of each post of the manifest, writes
  publish/build/script/SLUG.edn, and leaves alone a post whose inputs have the hash the
  last run remembered. A script whose post is gone is taken away. Returns the manifest,
  the scripts and what it did."
  []
  (let [manifest (common/manifest)
        lexicon  (lexicon)
        code     (common/hash-of (mapv common/read-text reader-files))
        made     (mapv (fn [post]
                         (let [slug (:slug post)
                               file (common/script-file slug)
                               hash (common/hash-of [code lexicon (inputs manifest post)])
                               kept (when (and (common/unchanged? :script slug hash) (fs/exists? file))
                                      (common/read-edn file))]
                           (if kept
                             {:script kept :fresh false}
                             (let [script (script-of manifest post lexicon)]
                               (common/write-edn! file script)
                               (common/remember! :script slug hash)
                               {:script script :fresh true}))))
                       (:posts manifest))
        slugs    (set (map :slug (:posts manifest)))
        folder   (common/build-path "script")
        gone     (vec (remove #(slugs (str/replace (fs/file-name %) #"\.edn$" ""))
                              (when (fs/exists? folder) (fs/glob folder "*.edn"))))]
    (run! fs/delete gone)
    {:manifest manifest
     :lexicon  lexicon
     :scripts  (mapv :script made)
     :fresh    (count (filter :fresh made))
     :kept     (count (remove :fresh made))
     :gone     (count gone)}))

(defn- report
  [{:keys [manifest lexicon scripts fresh kept gone]}]
  (let [{:keys [posts utterances kinds words hours longest nav waiting]} (tally manifest scripts)
        files (map (comp common/script-file :slug) scripts)]
    (println (str "posts " posts ", scripts made " fresh ", unchanged since the last run " kept
                  (when (pos? gone) (str ", and " gone " scripts of posts that are gone taken away"))))
    (println (str "utterances " utterances ": " (str/join ", " (map (fn [[kind n]] (str (name kind) " " n)) kinds))))
    (println (str "words to be spoken " words))
    (println (str "hours at " words-a-minute " words a minute " (format "%.2f" hours)))
    (println (str "longest utterance shown " longest " characters of at most " limit))
    (println (str "left out: " nav " blocks of series navigation and " (reduce + (map :blocks waiting)) " waiting placeholders"
                  (when (seq waiting)
                    (str ", in " (str/join " and " (map #(str "post " (format "%02d" (:n %)) " " (:slug %)) waiting))))))
    (println (str "lexicon " (count lexicon) " words: " (str/join ", " (sort (keys lexicon)))))
    (println (str (fs/unixify (fs/relativize common/root (common/build-path "script"))) " holds " (count files) " scripts, "
                  (reduce + (map fs/size files)) " bytes"))))

(defn -main
  "bb guide:script."
  [& _]
  (try
    (report (make!))
    (catch clojure.lang.ExceptionInfo e
      (if (or (:stop (ex-data e)) (:file (ex-data e)))
        (do (binding [*out* *err*] (println (ex-message e)))
            (System/exit 1))
        (throw e)))))
