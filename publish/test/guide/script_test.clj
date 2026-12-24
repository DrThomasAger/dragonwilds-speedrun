(ns guide.script-test
  "Tests of the Spoken Script.

  The centre of them is the proof over all 34 posts: what a voice is given to say holds no
  mark, no address, no digit and no sign, and what a reader is shown is the post's own
  words in pieces of at most 280 characters. The small tests before it give one post of
  delightful words to the stage and look at each rule alone. Tests that write use a folder
  of their own inside the scratch folder and take it away again."
  (:require [babashka.fs :as fs]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [guide.common :as common]
            [guide.manifest :as manifest]
            [guide.script :as script]))

;; ---------------------------------------------------------------------------------------
;; What the tests share

(def ^:private scratch
  (delay (let [parent (common/scratch-dir)]
           (fs/create-dirs parent)
           (str (fs/create-temp-dir {:dir parent :prefix "script-test-"})))))

(use-fixtures :once
  (fn [tests]
    (tests)
    (when (realized? scratch)
      (fs/delete-tree @scratch))))

(def ^:private bb
  "The Babashka that runs these tests, for the tests that start another."
  (.orElse (.command (.info (java.lang.ProcessHandle/current))) "bb"))

(def ^:private series
  "The manifest of the 34 posts, read afresh once for all the tests."
  (delay (manifest/build)))

(def ^:private lexicon
  "The lexicon of the guide, publish/lexicon.edn."
  (delay (script/lexicon)))

(def ^:private scripts
  "The script of each of the 34 posts, made once for all the tests."
  (delay (mapv #(script/script-of @series % @lexicon) (:posts @series))))

(defn- all-utterances
  "Every utterance of the series, each with the number of its post."
  []
  (for [[post script] (map vector (:posts @series) @scripts)
        utterance     (:utterances script)]
    (assoc utterance :post (:n post))))

(defn- holding
  "The first five utterances whose words under k hold the pattern, each as post, id and words."
  [k pattern]
  (vec (take 5 (for [utterance (all-utterances) :when (re-find pattern (k utterance))]
                 [(:post utterance) (:id utterance) (k utterance)]))))

(def ^:private site
  {:name "Raid Lab" :series "Beat 6:50" :base-url "https://example.org/joy/" :author "Dr. Thomas Ager"
   :language "en-GB" :hub "sunbeam"})

(defn- a-post
  "A post as the manifest holds it, read from Markdown by the reader of the manifest."
  [n slug title markdown]
  (let [source (str "joy/" (format "%02d" n) "-" slug ".md")]
    {:n n :slug slug :title title :source source :prev nil :next nil
     :blocks (manifest/read-blocks source (map-indexed (fn [i line] [(inc i) line]) (str/split markdown #"\n" -1)))}))

(defn- a-series
  "A manifest of these posts in this order, each knowing the one before and the one after."
  [& posts]
  {:site  site
   :posts (mapv (fn [before post after] (assoc post :prev (:slug before) :next (:slug after)))
                (cons nil posts) posts (concat (rest posts) [nil]))})

(defn- spoken
  "The utterances of one post made of this Markdown."
  ([markdown] (spoken markdown {}))
  ([markdown lexicon]
   (let [held (a-series (a-post 22 "sunbeam" "Where does the sunbeam land?" markdown))]
     (:utterances (script/script-of held (first (:posts held)) lexicon)))))

(defn- body
  "The utterances of the blocks of this Markdown, without the opening and the closing, each
  as what it shows and what it says."
  ([markdown] (body markdown {}))
  ([markdown lexicon]
   (mapv (juxt :show :say) (rest (butlast (spoken markdown lexicon))))))

(defn- reads
  "How a few words are said when they stand inside a sentence."
  ([words] (reads words {}))
  ([words lexicon] (subs (script/say (str "a " words) lexicon) 2)))

(defn- stopped
  "The sentence of the stop that f ran into, or nil when f ran on."
  [f]
  (try (f) nil
       (catch clojure.lang.ExceptionInfo e
         (when (:stop (ex-data e))
           (ex-message e)))))

(defn- squashed
  "Words with every run of white space made one space."
  [text]
  (str/trim (str/replace (str text) #"\s+" " ")))

(defn- sentence
  "A sentence of joy that is exactly n characters long, its full stop counted."
  [n]
  (let [last-word (["joy" "glow" "light" "candle"] (rem n 4))]
    (str "Joy " (str/join " " (concat (repeat (- (quot n 4) 2) "joy") [last-word])) ".")))

(defn- phrase
  "Words of joy that are exactly n characters long, with no full stop."
  [n]
  (str/lower-case (subs (sentence (inc n)) 0 n)))

;; ---------------------------------------------------------------------------------------
;; Numbers, times and versions as words

(deftest numbers-are-written-out-in-words
  (is (= ["zero" "seven" "twenty-two" "forty-four" "one hundred" "one hundred and one" "four hundred and ten"
          "one thousand one hundred and eleven" "one thousand seven hundred and seventeen" "twenty thousand"
          "one million and five"]
         (map script/cardinal [0 7 22 44 100 101 410 1111 1717 20000 1000005])))
  (is (= ["first" "second" "third" "fifth" "twelfth" "twentieth" "twenty-second" "forty-fourth" "one hundredth"]
         (map script/ordinal [1 2 3 5 12 20 22 44 100])))
  (testing "inside a sentence"
    (is (= "Agility forty-four" (reads "Agility 44")))
    (is (= "twenty-two lanterns, forty-four candles." (reads "22 lanterns, 44 candles.")))
    (is (= "twenty thousand runs" (reads "20,000 runs")))
    (is (= "one thousand one hundred and eleven point five" (reads "1,111.5")))
    (is (= "one thousand seven hundred and seventeen" (reads "1717")))
    (is (= "zero" (reads "0")))
    (is (= "oh three" (reads "03")) "a number that opens with 0 is said digit by digit"))
  (testing "a number with a point keeps every digit after it"
    (is (= "eighty-one point five two" (reads "81.52")))
    (is (= "zero point oh eight one two" (reads "0.0812")))
    (is (= "four hundred and ten point oh oh" (reads "410.00")))
    (is (= "zero point oh" (reads "0.0"))))
  (testing "a place in a row"
    (is (= "first BD" (reads "1st BD")))
    (is (= "third checkpoint" (reads "3rd checkpoint")))
    (is (= "twenty-second" (reads "22nd")))
    (is (= "forty-fourth" (reads "44th"))))
  (testing "a number that opens what is shown opens what is said with a capital"
    (is (= "Twenty-two lanterns" (script/say "22 lanterns")))
    (is (= "Six fifty versus seven oh one, split by split" (script/say "6:50 vs 7:01, split by split")))
    (is (= "Number: one" (script/say "#: 1")))))

(deftest a-run-time-is-read-the-way-runners-say-it
  (testing "the five the prompt gives"
    (is (= "six fifty" (reads "6:50")))
    (is (= "six fifty" (reads "6:50.000")))
    (is (= "seven oh one point nine seven" (reads "7:01.97")))
    (is (= "one twenty-one point five" (reads "1:21.5")))
    (is (= "fifty-one point seven seconds" (reads "0:51.7"))))
  (testing "the ways the posts write them"
    (is (= "fifty-one point seven seconds" (reads "0:51.70")))
    (is (= "six fifty" (reads "6:50.00")))
    (is (= "six forty-eight point one" (reads "6:48.10")))
    (is (= "eight oh two point oh one" (reads "8:02.01")))
    (is (= "twenty-six twelve" (reads "26:12")))
    (is (= "seven seconds" (reads "0:07")))
    (is (= "one second" (reads "0:01")))
    (is (= "the start" (reads "0:00")) "the place where a video begins")
    (is (= "one minute three point one seconds" (reads "1:03.10")) "one oh three point one is heard as more than a hundred seconds")
    (is (= "one minute zero point four four seconds" (reads "1:00.44")))
    (is (= "one oh four" (reads "1:04")) "with nothing after the point it is heard as a time")
    (is (= "one eleven point two two" (reads "1:11.22")))
    (is (= "five minutes" (reads "5:00")))
    (is (= "one minute" (reads "1:00")))
    (is (= "one oh two oh three" (reads "1:02:03")))
    (is (= "seven forty point eight four" (reads "7.40.84")) "a time a runner typed with dots"))
  (testing "a time keeps the marks around it"
    (is (= "sub-six fifty." (reads "sub-6:50.")))
    (is (= "the clips, seven oh one, five thirty-three, show it" (reads "the clips (7:01, 5:33) show it")))
    (is (= "TexasPete six fifty: eighty-one point five two seconds" (reads "TexasPete 6:50: 81.52 s")))
    (is (= "at two thirteen: \"go\"" (reads "at 2:13: \"go\"")))
    (is (= "one twenty-two point seven slash two twenty-three point two" (reads "1:22.70 / 2:23.20")))))

(deftest a-version-is-read-group-by-group
  (is (= "one point oh point one point two" (reads "1.0.1.2")))
  (is (= "one point oh point oh point six plus" (reads "1.0.0.6+")))
  (is (= "zero point twelve point one" (reads "0.12.1")))
  (is (= "one point oh point one point x" (reads "1.0.1.x")))
  (is (= "one point oh" (reads "1.0")) "two groups are a number with a point, and read the same")
  (is (= "patch one point oh point one point two." (reads "patch 1.0.1.2.")))
  (is (= "one point oh point one point two slash one point oh point one point three" (reads "1.0.1.2/1.0.1.3")))
  (is (= "pre-one point oh point one" (reads "pre-1.0.1"))))

(deftest signs-are-read-as-words
  (testing "percent, about, times, to, and, plus"
    (is (= "fifty percent" (reads "50%")))
    (is (= "Any percent board" (reads "Any% board")))
    (is (= "about four point seven seconds" (reads "~4.7 s")))
    (is (= "twenty-two times forty-four" (reads "22 × 44")))
    (is (= "C zero to C one" (reads "C0 → C1")))
    (is (= "Phase Dash and Surge combo" (reads "Phase Dash & Surge combo")))
    (is (= "twenty Air plus ten Astral" (reads "20 Air + 10 Astral")))
    (is (= "Q plus three" (reads "Q+3")))
    (is (= "three plus frames" (reads "3+ frames"))))
  (testing "and the others the posts hold"
    (is (= "plus or minus zero point one seconds" (reads "±0.1 s")))
    (is (= "about plus or minus zero point three seconds" (reads "about +-0.3 s")))
    (is (= "minus eleven point four oh" (reads "−11.40")))
    (is (= "minus twenty-two lanterns" (reads "-22 lanterns")))
    (is (= "eighty-one point five two plus sixty-one point one oh equals one hundred and forty-two point six two"
           (reads "81.52 + 61.10 = 142.62")))
    (is (= "number one" (reads "#1")))
    (is (= "air slash phase dash" (reads "air/phase dash")))
    (is (= "ten slash one hundred rate" (reads "10/100 rate")))
    (is (= "sigma zero point oh nine oh eight" (reads "σ 0.0908")))
    (is (= "any targeted spell" (reads "[any targeted spell]")) "square brackets are not read")
    (is (= "Sir Rebral" (reads "Sir_Rebral")) "an underscore inside a name parts two words")
    (is (= "speedrun dot com slash Runescape Dragonwilds" (reads "speedrun.com/Runescape_Dragonwilds")))
    (is (= "Zilko, dot zilko" (reads "Zilko (.zilko)")))
    (is (= "a, b" (reads "a - b")) "a dash between words is a pause")
    (is (= "puzzle!" (reads "puzzle! :)")) "a smiling face is not read")
    (is (= "\"joy\" and 'light'" (reads "“joy” and ‘light’"))))
  (testing "dots that mark words left out are a pause"
    (is (= "used, sorry" (reads "used.. sorry")))
    (is (= "here, instead" (reads "here … instead")))
    (is (= "region. Added new" (reads "region… Added new")))
    (is (= "to jump, at the height" (reads "to jump ... at the height")))
    (is (= "every time. I recommend" (reads "every time. ... I recommend")))
    (is (= "our slam attack." (reads "our slam attack ..."))))
  (testing "a sign with no word stops the run"
    (is (= (str "a voice has no word for \"€\" in \"a lantern for €22\", which so far reads \"a lantern for €twenty-two\"; "
                "guide.script needs a rule for it, or publish/lexicon.edn the word that holds it")
           (stopped #(script/say "a lantern for €22"))))))

(deftest a-parenthesis-is-the-pause-a-voice-makes-for-it
  (is (= "The raid of Dragonwilds, a chain of floating islands, ends at Kuldra."
         (script/say "The raid of Dragonwilds (a chain of floating islands) ends at Kuldra.")))
  (is (= "Agility five, infobox: eight, five Air runes" (script/say "Agility 5 (infobox: 8), 5 Air runes")))
  (is (= "It works, demo, no timer." (script/say "It works (demo, no timer).")))
  (is (= "wes seven nine one eight, ChiefWes: the rib clip" (script/say "wes7918 (ChiefWes): the rib clip")))
  (is (= "\"NEW, Skip the area, thank you Sir Rebral, FAST\"" (script/say "\"(NEW) Skip the area (thank you @Sir_Rebral) FAST\"")))
  (is (= "perk \"Death From Above!\", Attack twenty-five" (script/say "perk \"Death From Above!\" (Attack 25)")))
  (is (= "Open the ring. It closes again." (script/say "Open the ring. (It closes again.)"))))

(deftest a-sentence-inside-an-utterance-opens-with-a-capital
  (testing "a voice takes a full stop before a small letter for the dot of a short form and reads on, so what is said raises the letter"
    (is (= "Confirm it every session. One point oh point one point three is a silent hotfix."
           (script/say "Confirm it every session. 1.0.1.3 is a silent hotfix.")))
    (is (= "Bind both to number keys. Loopuleasa spams them." (script/say "Bind both to number keys. loopuleasa spams them."))))
  (testing "words that read on after a closing quotation mark or a question mark stay as they are"
    (is (= "\"Raid.\" and \"Fixed an issue.\"" (script/say "\"Raid.\" and \"Fixed an issue.\"")))
    (is (= "Which skips do you use? and How do you jump?" (script/say "Which skips do you use? and How do you jump?")))))

(deftest a-range-of-numbers-is-read-with-to
  (is (= "Repeat steps two to six as needed!" (reads "Repeat steps 2-6 as needed!")))
  (is (= "twenty-two to forty-four" (reads "22-44")))
  (is (= "twenty-two to forty-four lanterns" (reads "22–44 lanterns")) "a dash between two numbers is a range too")
  (is (= "lanterns, and candles" (reads "lanterns — and candles")) "and a dash between words is a pause")
  (is (= "the second rock, about four thirty-five to four forty, instead" (reads "the second rock (~4:35 - 4:40) instead")))
  (testing "a hyphen that joins a number to a word stays, and a date is no range"
    (is (= "forty-five-second cooldown" (reads "45-second cooldown")))
    (is (= "one-in-one thousand" (reads "1-in-1,000")))
    (is (= "the fourteenth of October twenty twenty-six" (reads "2026-10-14")))))

(deftest units-dates-and-short-forms-are-said-in-full
  (testing "s after a number is seconds and m is metres"
    (is (= "eight seconds" (reads "8 s")))
    (is (= "one second" (reads "1 s")))
    (is (= "three seconds." (reads "3s.")))
    (is (= "one point five seconds" (reads "1.5s")))
    (is (= "forty-nine point oh seconds" (reads "49.0 s")))
    (is (= "Time, seconds" (reads "Time (s)")))
    (is (= "eight metres" (reads "8 m"))))
  (testing "a date is the day of its month"
    (is (= "the third of November twenty twenty-six" (reads "3 November 2026")))
    (is (= "on the fourteenth of October," (reads "on 14 October,")))
    (is (= "the fifteenth of September twenty twenty-six" (reads "15 Sep 2026")))
    (is (= "the twenty-seventh of October and the second of November" (reads "27 October and 2 November")))
    (is (= "is the twenty-third of October twenty twenty-six hotfix" (reads "is the 23 October 2026 hotfix"))
        "a date that follows the takes no second the")
    (is (= "twenty twenty-six" (reads "2026")))
    (is (= "ten fourteen twenty-six" (reads "10/14/26")) "a date typed with strokes is read as typed")
    (is (= "seventeen ten twenty twenty-six" (reads "17.10.2026")))
    (is (= "fifty slash two hundred slash four hundred XP at level one slash forty-eight slash eighty-five"
           (reads "50/200/400 XP at level 1/48/85"))
        "numbers between strokes that are no date keep their strokes"))
  (testing "a name that mixes letters and digits"
    (is (= "wes seven nine one eight" (reads "wes7918")))
    (is (= "notmusty one" (reads "notmusty1")))
    (is (= "PS five" (reads "PS5")))
    (is (= "L one" (reads "L1")))
    (is (= "C eleven" (reads "C11")))
    (is (= "Q one E" (reads "Q1E")))
    (is (= "two H staff" (reads "2H staff"))))
  (testing "the @ before a name is not read"
    (is (= "Sector via Sir Rebral" (reads "@Sector via @Sir_Rebral")))
    (is (= "texaspete dot two one seven three, and wes seven nine one eight" (reads "@texaspete.2173 … and @wes7918"))))
  (testing "short forms of plain English"
    (is (= "Doctor Thomas Ager" (reads "Dr. Thomas Ager")))
    (is (= "omitted, for example health, inventory" (reads "omitted (e.g. health, inventory)")))
    (is (= "six fifty versus seven oh one" (reads "6:50 vs 7:01")))
    (is (= "ten frames per second" (reads "10 fps")))))

(deftest code-is-read-as-keys-files-and-identifiers
  (is (= [["Run path: docs/runpath.md and js/data/raid.js, game 2689lo91, file .lss, name statusPrior."
           (str "Run path: docs slash runpath dot M D and J S slash data slash raid dot J S, "
                "game two six eight nine L O nine one, file dot L S S, name status Prior.")]]
         (body "Run path: `docs/runpath.md` and `js/data/raid.js`, game `2689lo91`, file `.lss`, name `statusPrior`.")))
  (is (= [["Press Q, then 7, then Shift." "Press Q, then seven, then Shift."]]
         (body "Press **`Q`**, then `7`, then `Shift`."))))

;; ---------------------------------------------------------------------------------------
;; Links

(deftest a-parenthesis-that-holds-only-a-link-is-shown-and-not-said
  (is (= [["Nanobit gives the verdict: \"clearly can be done sub 7\" (7:01 description)."
           "Nanobit gives the verdict: \"clearly can be done sub seven\"."]]
         (body "***Nanobit*** gives the verdict: *\"clearly can be done sub 7\"* ([7:01 description](https://youtu.be/sunbeam?t=0)).")))
  (testing "several in one line"
    (is (= [["Nanobit: \"stay to the RIGHT\" (6:16); \"use them now.\" (6:20)"
             "Nanobit: \"stay to the RIGHT\"; \"use them now.\""]]
           (body "***Nanobit***: \"stay to the RIGHT\" ([6:16](https://youtu.be/sunbeam?t=376)); \"use them now.\" ([6:20](https://youtu.be/sunbeam?t=380))"))))
  (testing "one that points at another post of the series"
    (is (= [["Leggings of Lightness make Windstep cost zero runes (gear post)."
             "Leggings of Lightness make Windstep cost zero runes."]]
           (body "Leggings of Lightness make Windstep cost zero runes ([gear post](/sunbeam/)).")))))

(deftest every-other-link-is-read-as-its-words
  (is (= [["Open the Raid Lab and read Where is the 6:50 won?."
           "Open the Raid Lab and read Where is the six fifty won?"]]
         (body "Open [the Raid Lab](https://example.org/lab) and read **[Where is the 6:50 won?](/sunbeam/)**.")))
  (testing "a parenthesis that holds more than a link is read in full"
    (is (= [["The lantern is lit (see the 22 lanterns, row 44)."
             "The lantern is lit, see the twenty-two lanterns, row forty-four."]]
           (body "The lantern is lit (see [the 22 lanterns](https://example.org/lanterns), row 44)."))))
  (testing "no address reaches what is shown or what is said"
    (let [[[shown said]] (body "Read [speedrun.com/Sunbeam_22](https://www.speedrun.com/Sunbeam_22) today.")]
      (is (= "Read speedrun.com/Sunbeam_22 today." shown))
      (is (= "Read speedrun dot com slash Sunbeam twenty-two today." said)))))

;; ---------------------------------------------------------------------------------------
;; The lexicon

(deftest the-lexicon-maps-a-written-word-to-how-it-is-said
  (let [one-entry {"L0TU5" "Lotus"}]
    (testing "the mechanism, with one entry"
      (is (= "the L zero TU five site" (reads "the L0TU5 site"))
          "without the entry the rules can only spell the name out, which is why it is needed")
      (is (= "the Lotus site" (reads "the L0TU5 site" one-entry)))
      (is (= "Lotus's guide, on Lotus." (reads "L0TU5's guide, on L0TU5." one-entry)))
      (is (= [["The L0TU5 site holds 22 lanterns." "The Lotus site holds twenty-two lanterns."]]
             (body "The **L0TU5** site holds 22 lanterns." one-entry))
          "what is shown keeps the word as the post wrote it"))
    (testing "a word is matched whole and with its capitals as written"
      (is (= "l zero tu five" (reads "l0tu5" one-entry)))
      (is (= "the sunbeams of a sun beam" (reads "the sunbeams of a sunbeam" {"sunbeam" "sun beam"})))
      (is (= "Estimated seconds" (reads "Est. s" {"Est." "Estimated"})) "a word may end with its dot"))
    (testing "what the lexicon says is kept as it is, and the longer word wins"
      (is (= "one A-O-E spell and a moon beam" (reads "1 AoE spell and a moonbeam22" {"AoE" "A-O-E" "moonbeam22" "moon beam" "moonbeam" "sunbeam"}))))
    (testing "code and the name of who said a quotation go through it too"
      (is (= [["Press Esc." "Press Escape."]] (body "Press `Esc`." {"Esc" "Escape"})))
      (is (= ["Lotus wrote:" "Lotus: \"Joy.\""]
             (map second (body "***L0TU5*** wrote:\n\n> \"Joy.\" ([note](https://example.org/joy))" one-entry)))))))

(deftest the-lexicon-file-is-read-and-checked
  (let [file (str (fs/path @scratch "lexicon" "joy.edn"))]
    (is (= {} (script/read-lexicon file)) "no file is an empty lexicon")
    (common/write-text! file "{\"Sunbeam22\" \"sun beam twenty-two\"}\n")
    (is (= {"Sunbeam22" "sun beam twenty-two"} (script/read-lexicon file)))
    (common/write-text! file "{\"Sunbeam22\" \"sunbeam 22\"}\n")
    (is (= (str file ": the lexicon says \"Sunbeam22\" as \"sunbeam 22\", where a word is said in letters, spaces, hyphens and apostrophes alone")
           (stopped #(script/read-lexicon file))))
    (common/write-text! file "[\"Sunbeam22\"]\n")
    (is (= (str file ": the lexicon is a map from a written word to how it is said, both as text")
           (stopped #(script/read-lexicon file))))
    (binding [script/*lexicon-file* file]
      (common/write-text! file "{\"Moonbeam44\" \"moon beam\"}\n")
      (is (= {"Moonbeam44" "moon beam"} (script/lexicon)) "the stage reads the file it is pointed at"))))

(deftest the-lexicon-of-the-guide-holds-only-words-the-posts-use
  (is (seq @lexicon))
  (doseq [[written said] @lexicon]
    (let [whole (re-pattern (str "(?<![\\p{L}\\d])" (java.util.regex.Pattern/quote written) "(?![\\p{L}\\d])"))
          using (filter #(re-find whole (:show %)) (all-utterances))]
      (is (seq using) (str written " is in the lexicon and in no post, so the entry is not needed"))
      (is (some #(str/includes? (:say %) said) using) (str written " is said " said " where it is shown"))
      (is (not-any? #(re-find whole (:say %)) (all-utterances)) (str written " is never said as it is written")))))

;; ---------------------------------------------------------------------------------------
;; The utterances of one post

(deftest a-post-opens-with-its-title-the-series-and-the-author
  (let [held  (a-series (a-post 0 "sunbeam" "Where does the sunbeam land at 6:50?" "A lantern.")
                        (a-post 1 "moonbeam" "The 22 moonbeams" "A candle.")
                        (a-post 2 "starlight" "Starlight on 1.0.1.2!" "A star."))
        said  (fn [i] (:utterances (script/script-of held (nth (:posts held) i) {})))
        ends  (fn [i] (map #(select-keys % [:id :block :kind :show :say]) [(first (said i)) (last (said i))]))]
    (is (= [{:id "u001" :block nil :kind :opening
             :show "Where does the sunbeam land at 6:50? From the series Beat 6:50, by Dr. Thomas Ager."
             :say  "Where does the sunbeam land at six fifty? From the series Beat six fifty, by Doctor Thomas Ager."}
            {:id "u003" :block nil :kind :closing
             :show "Next in the series: The 22 moonbeams. The whole guide can be read, heard and watched on the Raid Lab site."
             :say  "Next in the series: The twenty-two moonbeams. The whole guide can be read, heard and watched on the Raid Lab site."}]
           (ends 0)))
    (is (= [{:id "u001" :block nil :kind :opening
             :show "The 22 moonbeams. From the series Beat 6:50, by Dr. Thomas Ager."
             :say  "The twenty-two moonbeams. From the series Beat six fifty, by Doctor Thomas Ager."}
            {:id "u003" :block nil :kind :closing
             :show "Next in the series: Starlight on 1.0.1.2! The whole guide can be read, heard and watched on the Raid Lab site."
             :say  "Next in the series: Starlight on one point oh point one point two! The whole guide can be read, heard and watched on the Raid Lab site."}]
           (ends 1)))
    (testing "the last post closes by naming the series hub"
      (is (= {:id "u003" :block nil :kind :closing
              :show (str "This is the last post of the series. The series hub is: Where does the sunbeam land at 6:50? "
                         "The whole guide can be read, heard and watched on the Raid Lab site.")
              :say  (str "This is the last post of the series. The series hub is: Where does the sunbeam land at six fifty? "
                         "The whole guide can be read, heard and watched on the Raid Lab site.")}
             (second (ends 2)))))
    (testing "the opening and the closing are one utterance each, so a title too long for one stops the run"
      (let [held (a-series (a-post 0 "sunbeam" (sentence 280) "A lantern."))]
        (is (= (str "joy/00-sunbeam.md: the opening words are 327 characters, " (sentence 280)
                    " From the series Beat 6:50, by Dr. Thomas Ager., where one utterance shows at most 280")
               (stopped #(script/script-of held (first (:posts held)) {}))))))))

(deftest every-post-of-the-series-opens-and-closes-as-the-prompt-asks
  (let [posts  (:posts @series)
        author (get-in @series [:site :author])
        hub    (first posts)]
    (is (= "Dr. Thomas Ager" author))
    (doseq [[post script after] (map vector posts @scripts (concat (rest posts) [nil]))]
      (let [opening (first (:utterances script))
            closing (last (:utterances script))]
        (is (= :opening (:kind opening)))
        (is (= :closing (:kind closing)))
        (is (= [:opening :closing] (map :kind (filter #(nil? (:block %)) (:utterances script))))
            "they are the two utterances with no block")
        (is (str/starts-with? (:show opening) (:title post)))
        (is (str/ends-with? (:show opening) (str " From the series Beat 6:50, by " author ".")))
        (is (str/ends-with? (:say opening) " From the series Beat six fifty, by Doctor Thomas Ager."))
        (is (str/ends-with? (:show closing) " The whole guide can be read, heard and watched on the Raid Lab site."))
        (is (str/ends-with? (:say closing) " The whole guide can be read, heard and watched on the Raid Lab site."))
        (if after
          (is (str/starts-with? (:show closing) (str "Next in the series: " (:title after))))
          (is (str/starts-with? (:show closing) (str "This is the last post of the series. The series hub is: " (:title hub)))))))))

(deftest a-heading-is-one-utterance
  (is (= [{:id "u002" :block "b001" :kind :heading :show "Where is the 6:50 won?" :say "Where is the six fifty won?"}
          {:id "u003" :block "b002" :kind :paragraph :show "The 6:50 is TexasPete's run. It lasts 6:50.000."
           :say "The six fifty is TexasPete's run. It lasts six fifty."}]
         (rest (butlast (spoken "## Where is the 6:50 won?\n\nThe **6:50** is ***TexasPete's*** run. It lasts 6:50.000.")))))
  (is (= (count (filter #(and (= :heading (:kind %)) (not (script/left-out? %))) (mapcat :blocks (:posts @series))))
         (count (filter #(= :heading (:kind %)) (all-utterances))))
      "in the series there are as many heading utterances as headings"))

(deftest a-paragraph-is-cut-at-sentence-ends-into-the-fewest-even-parts
  (let [shows (fn [markdown] (mapv first (body markdown)))]
    (is (= [22 44 111 280] (map (comp count sentence) [22 44 111 280])) "a sentence of the test is as long as it is asked to be")
    (testing "a paragraph of at most 280 characters is one utterance"
      (let [paragraph (str/join " " [(sentence 120) (sentence 80) (sentence 78)])]
        (is (= 280 (count paragraph)))
        (is (= [paragraph] (shows paragraph)))))
    (testing "one character more and it is cut where a sentence ends, as evenly as the sentences allow"
      (let [paragraph (str/join " " [(sentence 120) (sentence 80) (sentence 79)])]
        (is (= 281 (count paragraph)))
        (is (= [(sentence 120) (str (sentence 80) " " (sentence 79))] (shows paragraph)))
        (is (= [(str (sentence 79) " " (sentence 80)) (sentence 120)]
               (shows (str/join " " [(sentence 79) (sentence 80) (sentence 120)]))))))
    (testing "the parts are the fewest the limit allows"
      (let [two (str (sentence 130) " " (sentence 130))]
        (is (= [two two] (shows (str two " " two))))
        (is (= [(sentence 270) (sentence 20) (sentence 270)] (shows (str/join " " (map sentence [270 20 270])))))))
    (testing "the dot of a short form or of a number that counts a step ends no sentence, so the cut falls at the comma"
      (doseq [inside [" by Dr. Thomas Ager," " (e.g. Sunbeam)," " vs. Moonbeam," " \"1.Windstep 2. Jump Attack 3. Q\","]]
        (is (= [(str (phrase 130) inside) (str (phrase 150) ".")]
               (shows (str (phrase 130) inside " " (phrase 150) ".")))
            inside))
      (is (= [(str (phrase 190) " at Runecrafting 16.") (str "Check " (phrase 150) ".")]
             (shows (str (phrase 190) " at Runecrafting 16. Check " (phrase 150) ".")))
          "and a number that closes a sentence does end it"))
    (testing "a sentence may open with a small letter, as a runner's name does"
      (is (= [(sentence 200) (str "loopuleasa spams both keys " (phrase 150) ".")]
             (shows (str (sentence 200) " loopuleasa spams both keys " (phrase 150) ".")))))
    (testing "a parenthesis that points at a source stays with the sentence before it, and the next sentence starts after it"
      (is (= [[(str "Nanobit: \"" (sentence 200) "\" (comment)") (str "Nanobit: \"" (sentence 200) "\"")]
              [(str "The run path reads " (phrase 150) ".") (str "The run path reads " (phrase 150) ".")]]
             (body (str "***Nanobit***: \"" (sentence 200) "\" ([comment](https://youtu.be/sunbeam)) The run path reads " (phrase 150) ".")))))
    (testing "a cut outside a quotation is taken before a more even one inside it"
      (let [quoted (str "Nanobit: \"" (sentence 120) " " (sentence 120) "\"")]
        (is (= [quoted (sentence 100)] (shows (str quoted " " (sentence 100)))))))
    (testing "a quotation too long for one utterance is cut where a sentence of it ends"
      (is (= [(str "Nanobit: \"" (sentence 200)) (str (sentence 200) "\"")]
             (shows (str "Nanobit: \"" (sentence 200) " " (sentence 200) "\"")))))
    (testing "a sentence longer than the limit is cut at a clause, then a comma, then a word"
      (is (= [(str (phrase 180) ";") (str (phrase 150) ".")]
             (shows (str (phrase 180) "; " (phrase 150) "."))))
      (is (= [(str (phrase 180) ",") (str (phrase 150) ".")]
             (shows (str (phrase 180) ", " (phrase 150) "."))))
      (let [parts (shows (sentence 700))]
        (is (= 3 (count parts)))
        (is (every? #(<= 200 (count %) script/limit) parts))
        (is (= (sentence 700) (str/join " " parts)))))
    (testing "what is said follows the same cuts"
      (is (= [[(str "The 22 lanterns burn. " (sentence 200)) (str "The twenty-two lanterns burn. " (sentence 200))]
              [(str "The 44 candles burn at 6:50. " (sentence 200)) (str "The forty-four candles burn at six fifty. " (sentence 200))]]
             (body (str "The 22 lanterns burn. " (sentence 200) " The 44 candles burn at 6:50. " (sentence 200))))))))

(deftest a-list-gives-one-utterance-for-each-item
  (is (= [{:id "u002" :block "b001" :kind :list :item 0 :show "Bank time early: 22 lanterns." :say "Bank time early: twenty-two lanterns."}
          {:id "u003" :block "b001" :kind :list :item 1 :show "Race your splits (video)." :say "Race your splits."}]
         (rest (butlast (spoken "- **Bank time early**: 22 lanterns.\n- Race your splits ([video](https://youtu.be/sunbeam))."))))
      "each holds the place of its item, counted from 0")
  (testing "an item of a numbered list shows its number, and the number is said with a pause after it"
    (is (= [["1. Windstep." "One, Windstep."]
            ["2. Q (opens the spell ring)." "Two, Q, opens the spell ring."]
            ["3. Repeat steps 1 to 2 at 0:07." "Three, Repeat steps one to two at seven seconds."]]
           (body "1. **Windstep.**\n2. **`Q`** (opens the spell ring).\n3. Repeat steps 1 to 2 at 0:07."))))
  (testing "steps counted inside one line are said the same way"
    (is (= [["Dotxy: \"1.Windstep 2. Jump Attack 3. Q (Spell Ring) 4. [any targeted aoe spell]\" (flight)"
             "Dotxy: \"one, Windstep; two, Jump Attack; three, Q, Spell Ring; four, any targeted aoe spell\""]]
           (body "- ***Dotxy***: \"1.Windstep 2. Jump Attack 3. Q (Spell Ring) 4. [any targeted aoe spell]\" ([flight](https://youtu.be/sunbeam))"))))
  (testing "an item over 280 characters is cut like a paragraph, and its parts hold the same :item"
    (let [long  (str "Lantern " (str/join " " (repeat 30 "lantern")) ". Candle " (str/join " " (repeat 30 "candle")) ".")
          said  (rest (butlast (spoken (str "- A star.\n- " long))))]
      (is (= [0 1 1] (map :item said)))
      (is (= long (str/join " " (map :show (rest said)))))))
  (testing "in the series"
    (let [lists (filter #(and (= :list (:kind %)) (not (script/left-out? %))) (mapcat :blocks (:posts @series)))
          said  (filter #(= :list (:kind %)) (all-utterances))]
      (is (= (reduce + (map (comp count :items) lists))
             (count (distinct (map (juxt :post :block :item) said))))
          "every item is spoken")
      (is (<= (- (count said) (reduce + (map (comp count :items) lists))) 5)
          "and hardly any item needs more than one utterance"))))

(deftest a-quotation-is-introduced-by-who-said-it-when-the-post-names-them
  (testing "by the name in the sentence that leads into it"
    (is (= [{:id "u002" :block "b001" :kind :paragraph
             :show "Flight. Dotxy posted a Sanctum route the same day:" :say "Flight. Dotxy posted a Sanctum route the same day:"}
            {:id "u003" :block "b002" :kind :quote :who "Dotxy"
             :show "\"Heyo, here's a new way in the 1.0.1.2 hotfix!\" (Sanctum flight)"
             :say  "Dotxy: \"Heyo, here's a new way in the one point oh point one point two hotfix!\""}]
           (rest (butlast (spoken "**Flight.** ***Dotxy*** posted a Sanctum route the same day:\n\n> \"Heyo, here's a new way in the 1.0.1.2 hotfix!\" ([Sanctum flight](https://youtu.be/sunbeam))")))))
    (is (= "Dotxy" (:who (last (butlast (spoken "The loop, in ***Dotxy's*** own words:\n\n> \"Repeat steps 2-6 as needed!\"")))))
        "a name written as whose it is gives the name"))
  (testing "by the words of the link to its source when that sentence names no one"
    (is (= [["The Raid category rules read, in full:" "The Raid category rules read, in full:"]
            ["\"Timer starts the first frame.\" (speedrun.com rules)" "speedrun dot com rules: \"Timer starts the first frame.\""]]
           (body "The Raid category rules read, in full:\n\n> \"Timer starts the first frame.\" ([speedrun.com rules](https://www.speedrun.com/joy))")))
    (is (= "speedrun.com"
           (:who (last (butlast (spoken "***Dotxy*** suggests one: *\"a macro\"*. The written rules add a clause:\n\n> \"Runs are expected to be performed in good faith.\" ([speedrun.com](https://www.speedrun.com/joy))")))))
        "a name in an earlier sentence of the paragraph before is not who said it"))
  (testing "and by no one when the post names no one"
    (is (= [{:id "u002" :block "b001" :kind :quote :show "Free: 44 lanterns. Open the Lab." :say "Free: forty-four lanterns. Open the Lab."}]
           (rest (butlast (spoken "> **Free: 44 lanterns.** Open [the Lab](https://example.org/lab)."))))))
  (testing "a quotation over 280 characters is cut like a paragraph; the first part is introduced and every part holds who said it"
    (let [long (str "\"Lantern " (str/join " " (repeat 30 "lantern")) ". Candle " (str/join " " (repeat 30 "candle")) ".\"")
          said (rest (butlast (spoken (str "The notes say:\n\n> " long " ([1.0.1 notes](https://example.org/notes))"))))]
      (is (= [nil "1.0.1 notes" "1.0.1 notes"] (map :who said)))
      (is (str/starts-with? (:say (nth said 1)) "One point oh point one notes: \"Lantern lantern"))
      (is (str/starts-with? (:say (nth said 2)) "Candle candle"))))
  (testing "in the series"
    (let [said (filter #(= :quote (:kind %)) (all-utterances))]
      (is (= #{"speedrun.com rules" "1.0.1 notes" "Dotxy" "IINo1goodII" "speedrun.com"} (set (keep :who said))))
      (is (= 7 (count (distinct (map (juxt :post :block) (filter :who said))))) "seven quotations name who said them")
      (is (every? #(str/starts-with? (:show %) "Free: the Beat 6:50 Raid Lab and checklist.")
                  (map first (vals (group-by (juxt :post :block) (remove :who said)))))
          "and the others are the note about the Raid Lab, which no one is quoted for"))))

(deftest a-table-gives-its-columns-and-then-each-row-as-a-sentence
  (is (= [{:id "u002" :block "b001" :kind :table
           :show "# · Runner · Time · Video" :say "The columns are number, Runner, Time and Video."}
          {:id "u003" :block "b001" :kind :table :row 0
           :show "1 · Sunbeam · 6:50.000 · watch" :say "Number: one; Runner: Sunbeam; Time: six fifty; Video: watch."}
          {:id "u004" :block "b001" :kind :table :row 1
           :show "2 · Moonbeam · 7:01" :say "Number: two; Runner: Moonbeam; Time: seven oh one."}
          {:id "u005" :block "b001" :kind :table :row 2
           :show "Total · 22.5 s" :say "Number: Total; Time: twenty-two point five seconds."}]
         (rest (butlast (spoken (str "| # | Runner | Time | Video |\n|---|---|---|---|\n"
                                     "| 1 | ***Sunbeam*** | **6:50.000** | [watch](https://youtu.be/sunbeam) |\n"
                                     "| 2 | Moonbeam | 7:01 | |\n"
                                     "| **Total** | | 22.5 s | |")))))
      "what is shown is the words of the cells, as the post wrote them, with a middle dot between two; what is said names each column before its value; an empty cell is passed over; each row holds its place, counted from 0")
  (testing "a value that ends its own sentence is followed by no semicolon and no second full stop"
    (is (= [["Patch · What it meant" "The columns are Patch and What it meant."]
            ["1.0.1 · Raid released. The era begins." "Patch: one point oh point one; What it meant: Raid released. The era begins."]
            ["\"Joy!\" · 44 lanterns (video)" "Patch: \"Joy!\" What it meant: forty-four lanterns."]]
           (body (str "| Patch | What it meant |\n|---|---|\n"
                      "| **1.0.1** | Raid released. The era begins. |\n"
                      "| \"Joy!\" | 44 lanterns ([video](https://youtu.be/sunbeam)) |")))))
  (testing "the name of a column is said without a pause inside it, and a place in a video with at"
    (is (= [["Lantern (PS) · Glow (s) · Clip · Total (1.0.1) (s)"
             "The columns are Lantern PS, Glow in seconds, Clip and Total one point oh point one in seconds."]
            ["Sunbeam (gold) · 44.5 · 0:07 · 1:01.10"
             "Lantern PS: Sunbeam, gold; Glow in seconds: forty-four point five; Clip: at seven seconds; Total one point oh point one in seconds: one minute one point one seconds."]
            ["Moonbeam · 22 · 0:00"
             "Lantern PS: Moonbeam; Glow in seconds: twenty-two; Clip: at the start."]
            ["Star · 11 · 17:17, 22:44"
             "Lantern PS: Star; Glow in seconds: eleven; Clip: seventeen seventeen, twenty-two forty-four."]]
           (body (str "| Lantern (PS) | Glow (s) | Clip | Total (1.0.1) (s) |\n|---|---|---|---|\n"
                      "| Sunbeam (gold) | 44.5 | [0:07](https://youtu.be/sunbeam?t=7) | 1:01.10 |\n"
                      "| Moonbeam | 22 | [0:00](https://youtu.be/moonbeam) | |\n"
                      "| Star | 11 | [17:17](https://youtu.be/star?t=1037), [22:44](https://youtu.be/star?t=1364) | |")))))
  (testing "a table of one column"
    (is (= [["Lanterns" "The column is Lanterns."] ["22 lit" "Lanterns: twenty-two lit."]]
           (body "| Lanterns |\n|---|\n| 22 lit |"))))
  (testing "a row whose sentence passes 280 characters is cut between two columns first, and each part is a sentence"
    (let [said (rest (butlast (spoken (str "| Lanterns | Candles | Stars |\n|---|---|---|\n"
                                           "| " (phrase 100) " | " (phrase 100) " | " (sentence 150) " " (sentence 50) " |"))))]
      (is (= [nil 0 0] (map :row said)))
      (is (= [(str (phrase 100) " · " (phrase 100)) (str (sentence 150) " " (sentence 50))]
             (map :show (rest said))))
      (is (= [(str "Lanterns: " (phrase 100) "; Candles: " (phrase 100) ".") (str "Stars: " (sentence 150) " " (sentence 50))]
             (map :say (rest said)))
          "the cut falls between two columns, though the last cell holds the end of a sentence too")))
  (testing "a cut right after the name of a column leaves no utterance with nothing to show"
    (is (= [["Lanterns" "The column is Lanterns."] [(sentence 280) (str "Lanterns: " (sentence 280))]]
           (body (str "| Lanterns |\n|---|\n| " (sentence 280) " |")))))
  (testing "in the series"
    (let [tables (filter #(and (= :table (:kind %)) (not (script/left-out? %))) (mapcat :blocks (:posts @series)))
          said   (filter #(= :table (:kind %)) (all-utterances))]
      (is (= (count tables) (count (remove :row said))) "one utterance names the columns of each table")
      (is (= (reduce + (map (comp count :rows) tables)) (count (filter :row said))
             (count (distinct (map (juxt :post :block :row) (filter :row said)))))
          "and every row is spoken, each as one utterance")
      (is (every? #(str/starts-with? (:say %) "The columns are ") (remove :row said))))))

(deftest a-block-that-waits-and-the-series-navigation-are-left-out-and-counted
  (is (= [["A lantern." "A lantern."] ["A candle." "A candle."]]
         (body (str "A lantern.\n\n{{update when the 44 lanterns are lit}}\n\nA candle.\n\n"
                    "<!-- series-nav -->\n**Series index:** [Sunbeam](/sunbeam/)\n<!-- /series-nav -->"))))
  (let [blocks   (mapcat :blocks (:posts @series))
        numbers  (script/tally @series @scripts)
        spoken   (set (map (juxt :post :block) (all-utterances)))
        left-out (for [post (:posts @series) block (:blocks post) :when (script/left-out? block)] [(:n post) (:id block)])]
    (is (= 100 (:nav numbers) (count (filter :nav blocks))))
    (is (= [{:n 31 :slug "scorned-wilderness-patch-history" :blocks 1}
            {:n 33 :slug "speedrun-com-raid-rules-explained" :blocks 1}]
           (:waiting numbers)))
    (is (= 102 (count left-out)))
    (is (not-any? spoken left-out) "no block that is left out has an utterance")
    (is (= (- (count blocks) 102) (count (remove (comp nil? second) spoken)))
        "and every other block has at least one")
    (is (not-any? #(re-find #"\{\{|\}\}|Series index|Previous:|Next →" (:show %)) (all-utterances)))))

(deftest what-this-stage-cannot-read-stops-the-run-with-the-file-and-the-line
  (is (= (str "joy/22-sunbeam.md line 3: a voice has no word for \"€\" in \"A candle costs €22.\", which so far reads "
              "\"A candle costs €twenty-two.\"; guide.script needs a rule for it, or publish/lexicon.edn the word that holds it")
         (stopped #(spoken "A lantern.\n\nA candle costs €22."))))
  (is (= "A candle costs twenty-two euros." (second (second (body "A lantern.\n\nA candle costs €22." {"€22" "twenty-two euros"}))))
      "and the lexicon is the way on")
  (let [held (a-series (assoc (a-post 22 "sunbeam" "Sunbeam" "A lantern.")
                              :blocks [{:id "b001" :kind :image :line 44 :text "" :html "<img>"}]))]
    (is (= (str "joy/22-sunbeam.md line 44: a block of kind :image, which the posts do not hold and this stage has no way to read aloud")
           (stopped #(script/script-of held (first (:posts held)) {})))))
  (let [held (a-series (assoc (a-post 22 "sunbeam" "Sunbeam" "A lantern.")
                              :blocks [{:id "b001" :kind :paragraph :line 44 :text "A lantern." :html "<p>A <u>lantern</u>.</p>"}]))]
    (is (= "joy/22-sunbeam.md line 44: the tag <u> inside a line; the manifest writes strong, em, code and a alone"
           (stopped #(script/script-of held (first (:posts held)) {})))))
  (let [held (assoc-in (a-series (a-post 22 "sunbeam" "Sunbeam" "A lantern.")) [:site :hub] "moonbeam-1717")]
    (is (= "joy/22-sunbeam.md: the series hub is \"moonbeam-1717\", which is no post of the manifest"
           (stopped #(script/script-of held (first (:posts held)) {}))))))

;; ---------------------------------------------------------------------------------------
;; The 34 posts

(deftest no-say-holds-a-mark-an-address-or-a-time-in-digits-and-no-show-passes-280
  (is (= 34 (count @scripts)))
  (testing "what a voice is given to say"
    (doseq [[what pattern] [["an asterisk" #"\*"]
                            ["an underscore mark" #"_"]
                            ["a square bracket" #"[\[\]]"]
                            ["a web address" #"(?i)https?:|://|www\.|\.(?:com|org|net|gg|be|io)\b|\.\p{L}|/"]
                            ["a vertical bar" #"\|"]
                            ["a digit followed by a colon and a digit" #"\d:\d"]
                            ["two curly braces" #"\{\{|\}\}"]]]
      (is (= [] (holding :say pattern)) (str "no :say holds " what)))
    (is (= [] (holding :say #"[^\p{IsLatin} .,;:?!'\"-]"))
        "more than was asked: it holds letters and plain punctuation alone, so no digit, no sign and no parenthesis at all")
    (is (= [] (holding :say #"\p{L}:\p{L}")) "and no time half read, such as six:fifty")
    (is (= [] (holding :say #"\. \p{Ll}")) "and no sentence that opens with a small letter, which a voice would run into the one before")
    (is (not-any? (comp str/blank? :say) (all-utterances)) "every utterance has words to say"))
  (testing "what a reader is shown"
    (is (= 280 script/limit))
    (is (= [] (vec (for [utterance (all-utterances) :when (> (count (:show utterance)) 280)]
                     [(:post utterance) (:id utterance) (count (:show utterance))])))
        "every :show is at most 280 characters")
    (is (<= 270 (reduce max (map (comp count :show) (all-utterances))) 280) "and the longest comes close to it")
    (is (not-any? (comp str/blank? :show) (all-utterances)))
    (is (= [] (holding :show #"\*\*|\]\(|\{\{|https?://|<[a-z/]")) "it holds no mark and no address"))
  (testing "and the same holds for the files bb guide:script wrote, read from publish/build/script as they are"
    (if (fs/exists? (common/build-path "script"))
      (let [files   (sort (map str (fs/glob (common/build-path "script") "*.edn")))
            written (mapcat (comp :utterances common/read-edn) files)]
        (is (= 34 (count files)))
        (is (= [] (vec (take 5 (filter #(re-find #"[*_\[\]|/]|\d:\d|\{\{|\}\}|(?i)https?:|www\.|\.\p{L}|[^\p{IsLatin} .,;:?!'\"-]" (:say %)) written)))))
        (is (= [] (vec (take 5 (filter #(> (count (:show %)) 280) written)))))
        (is (= (count (all-utterances)) (count written))))
      (println "publish/build/script is not written yet, so its files were not read"))))

(deftest every-utterance-is-as-the-contract-describes
  (doseq [[post script] (map vector (:posts @series) @scripts)]
    (let [utterances (:utterances script)
          blocks     (into {} (map (juxt :id identity)) (:blocks post))]
      (is (= [:slug :utterances] (keys script)))
      (is (= (:slug post) (:slug script)))
      (is (= (map #(format "u%03d" %) (range 1 (inc (count utterances)))) (map :id utterances)) "the ids count up from u001")
      (is (every? #(and (string? (:say %)) (string? (:show %))) utterances))
      (is (every? #(contains? #{:opening :heading :paragraph :list :table :quote :closing} (:kind %)) utterances))
      (is (every? #(= #{:id :block :kind :say :show} (disj (set (keys %)) :item :row :who)) utterances)
          "an utterance holds :id :block :kind :say :show, and :item, :row or :who where they apply")
      (is (every? #(= (:kind %) (:kind (blocks (:block %)))) (filter :block utterances))
          "the kind of an utterance is the kind of its block")
      (is (= (remove nil? (dedupe (map :block utterances)))
             (map :id (remove script/left-out? (:blocks post))))
          "the blocks are spoken in the order of the post, each in one stretch"))))

(deftest what-is-shown-is-the-posts-own-words
  (let [differing (atom [])
        checked   (atom 0)
        same!     (fn [post block expected shown]
                    (swap! checked inc)
                    (when (not= (squashed expected) (squashed shown))
                      (swap! differing conj [(:n post) (:id block) (squashed expected) (squashed shown)])))
        ;; the middle dot between two cells is a mark and no word
        cells     (fn [texts] (str/join " " (remove str/blank? texts)))
        undotted  (fn [shown] (str/replace (str/join " " shown) " · " " "))]
    (doseq [[post script] (map vector (:posts @series) @scripts)
            :let          [by-block (group-by :block (:utterances script))]
            block         (remove script/left-out? (:blocks post))
            :let          [said (by-block (:id block))]]
      (case (:kind block)
        (:heading :paragraph :quote)
        (same! post block (:text block) (str/join " " (map :show said)))

        :list
        (doseq [[i item] (map-indexed vector (:items block))]
          (same! post block
                 (str (when (:ordered block) (str (inc i) ". ")) (:text item))
                 (str/join " " (map :show (filter #(= i (:item %)) said)))))

        :table
        (do (same! post block (cells (map :text (:header block))) (undotted (map :show (remove :row said))))
            (doseq [[i row] (map-indexed vector (:rows block))]
              (same! post block (cells (map :text row)) (undotted (map :show (filter #(= i (:row %)) said))))))))
    (is (= [] (vec (take 5 @differing))) "the words shown, joined again, are the words of the manifest")
    (is (< 2000 @checked) "every heading, paragraph, quotation, list item, table header and table row was compared")
    (is (= [] (holding :show #"^The columns are |^Split: |^Requirement: ")) "a table shows no word the post did not write")))

(deftest every-row-of-the-series-is-said-as-a-sentence-that-names-each-column-before-its-value
  (let [unnamed (atom [])
        rows    (atom 0)]
    (doseq [[post script] (map vector (:posts @series) @scripts)
            block         (filter #(and (= :table (:kind %)) (not (script/left-out? %))) (:blocks post))
            [i row]       (map-indexed vector (:rows block))]
      (let [said    (str/lower-case (str/join " " (map :say (filter #(and (= (:id block) (:block %)) (= i (:row %))) (:utterances script)))))
            columns (for [[column cell] (map vector (:header block) row)
                          :when         (not (str/blank? (:text cell)))]
                      ;; a column is named without a pause, so Time (s) is Time in seconds
                      (-> (:text column) (str/replace "(s)" "in seconds") (str/replace #"[()]" "")
                          (script/say @lexicon) str/lower-case (str ":")))]
        (swap! rows inc)
        (when-not (loop [at 0, todo columns]
                    (if-let [column (first todo)]
                      (if-let [found (str/index-of said column at)]
                        (recur (+ found (count column)) (rest todo))
                        false)
                      true))
          (swap! unnamed conj [(:n post) (:id block) i said]))))
    (is (= [] (vec (take 3 @unnamed))) "each row says the name of every column that holds a value, in the order of the columns")
    (is (= (reduce + (map (comp count :rows) (filter #(= :table (:kind %)) (remove script/left-out? (mapcat :blocks (:posts @series))))))
           @rows))
    (is (< 400 @rows))))

(deftest the-three-samples-of-the-reply
  (let [said (fn [n shown] (some #(when (and (= n (:post %)) (= shown (:show %))) (:say %)) (all-utterances)))]
    (testing "a time, in post 25"
      (is (= (str "The Scorned Wilderness world record is TexasPete's six fifty, and it is won in the first three splits: "
                  "he reaches the Keep twenty-three point seven seconds ahead of Nanobit's seven oh one, "
                  "then gives back eleven point seven three seconds in Cataclysm Keep and Kuldra's Sanctum.")
             (said 25 (str "The Scorned Wilderness world record is TexasPete's 6:50.000, and it is won in the first three splits: "
                           "he reaches the Keep 23.7 seconds ahead of Nanobit's 7:01, "
                           "then gives back 11.73 seconds in Cataclysm Keep and Kuldra's Sanctum.")))))
    (testing "a table row, in post 07"
      (is (= (str "Split: three, The Shattered Stronghold; TexasPete six fifty: fifty-one point seven seconds; "
                  "Nanobit seven oh one: one minute three point one seconds; Faster: TexasPete by eleven point four seconds.")
             (said 7 "3. The Shattered Stronghold · 0:51.70 · 1:03.10 · TexasPete by 11.4 s"))))
    (testing "a quotation, in post 32"
      (is (= "Dotxy: \"Heyo, here's a new way to get through Kuldra's Sanctum quick in the Runescape Dragon wilds one point oh point one point two hotfix!\""
             (said 32 "\"Heyo, here's a new way to get through Kuldra's Sanctum quick in the Runescape Dragonwilds 1.0.1.2 hotfix!\" (Sanctum flight)"))))))

;; ---------------------------------------------------------------------------------------
;; The stage

(deftest the-same-manifest-gives-the-same-script-byte-for-byte
  (testing "made twice in one run"
    (is (= (map common/edn-text @scripts)
           (map #(common/edn-text (script/script-of @series % @lexicon)) (:posts @series)))))
  (testing "written by two runs of the stage into two folders, the second from the manifest the first one read"
    (let [texts (fn [folder]
                  (binding [common/*build-dir* (str (fs/path @scratch folder "build"))]
                    (common/write-edn! (common/manifest-file) @series)
                    (script/make!)
                    (mapv #(common/read-text (common/script-file (:slug %))) (:posts @series))))
          first-run  (texts "one")
          second-run (texts "two")]
      (is (= 34 (count first-run)))
      (is (every? string? first-run))
      (is (= first-run second-run))
      (is (= first-run (map common/edn-text @scripts)) "a script file is the script, laid out the one steady way"))))

(deftest the-stage-writes-each-script-and-leaves-alone-what-has-not-changed
  (let [lexicon-file (str (fs/path @scratch "stage" "lexicon.edn"))]
    (common/write-text! lexicon-file (common/read-text script/*lexicon-file*))
    (binding [common/*build-dir*    (str (fs/path @scratch "stage" "build"))
              script/*lexicon-file* lexicon-file]
      (common/write-edn! (common/manifest-file) @series)
      (let [did       (fn [] (select-keys (script/make!) [:fresh :kept :gone]))
            first-run (script/make!)
            slug      (:slug (nth (:posts @series) 22))
            bytes     (fn [] (mapv #(common/read-text (common/script-file (:slug %))) (:posts @series)))
            written   (bytes)]
        (is (= {:fresh 34 :kept 0 :gone 0} (select-keys first-run [:fresh :kept :gone])))
        (is (= @scripts (:scripts first-run)))
        (is (= 34 (count (fs/glob (common/build-path "script") "*.edn"))))
        (is (= {:slug slug :utterances (:utterances (nth @scripts 22))} (common/read-edn (common/script-file slug)))
            "a script file holds {:slug :utterances}")
        (testing "a second run makes no script again and changes no byte"
          (is (= {:fresh 0 :kept 34 :gone 0} (did)))
          (is (= written (bytes))))
        (testing "a post whose remembered hash differs is made again, alone"
          (common/remember! :script slug (common/hash-of "an older sunbeam"))
          (is (= {:fresh 1 :kept 33 :gone 0} (did)))
          (is (= written (bytes))))
        (testing "a script that is gone is made again"
          (fs/delete (common/script-file slug))
          (is (= {:fresh 1 :kept 33 :gone 0} (did)))
          (is (= written (bytes))))
        (testing "a change in the manifest that no script is made from makes none again"
          (common/write-edn! (common/manifest-file) (assoc-in @series [:site :base-url] "https://example.org/joy/"))
          (is (= {:fresh 0 :kept 34 :gone 0} (did))))
        (testing "a post with a new title is made again, and so is the post before it, which names it as the next"
          (common/write-edn! (common/manifest-file) (assoc-in @series [:posts 22 :title] "Where do the 44 lanterns glow?"))
          (is (= {:fresh 2 :kept 32 :gone 0} (did)))
          (is (= "Where do the 44 lanterns glow? From the series Beat 6:50, by Dr. Thomas Ager."
                 (:show (first (:utterances (common/read-edn (common/script-file slug)))))))
          (is (= "Next in the series: Where do the forty-four lanterns glow? The whole guide can be read, heard and watched on the Raid Lab site."
                 (:say (last (:utterances (common/read-edn (common/script-file (:slug (nth (:posts @series) 21)))))))))
          (common/write-edn! (common/manifest-file) @series)
          (is (= {:fresh 2 :kept 32 :gone 0} (did)))
          (is (= written (bytes))))
        (testing "a script whose post is gone is taken away"
          (common/write-edn! (common/script-file "moonbeam-1717") {:slug "moonbeam-1717" :utterances []})
          (is (= {:fresh 0 :kept 34 :gone 1} (did)))
          (is (not (fs/exists? (common/script-file "moonbeam-1717")))))
        (testing "a word added to the lexicon makes the scripts again, and only what is said changes"
          (common/write-text! lexicon-file (pr-str (assoc @lexicon "Kuldra" "Sunbeam")))
          (is (= {:fresh 34 :kept 0 :gone 0} (did)))
          (let [after (mapv #(common/read-edn (common/script-file (:slug %))) (:posts @series))]
            (is (= (map #(map :show (:utterances %)) @scripts) (map #(map :show (:utterances %)) after)))
            (is (not= (map #(map :say (:utterances %)) @scripts) (map #(map :say (:utterances %)) after)))
            (is (not-any? #(re-find #"(?<!\p{L})Kuldra(?!\p{L})" (:say %)) (mapcat :utterances after)))
            (is (some #(re-find #"Sunbeam's Sanctum" (:say %)) (mapcat :utterances after))))
          (common/write-text! lexicon-file (common/read-text (common/in-root "publish" "lexicon.edn")))
          (is (= {:fresh 34 :kept 0 :gone 0} (did)))
          (is (= written (bytes)) "and the word taken out again gives back the same bytes"))
        (testing "the task prints the numbers of the series"
          (let [numbers (script/tally @series @scripts)
                words   (reduce + (map (comp script/count-words :say) (all-utterances)))
                printed (with-out-str (#'script/report first-run))]
            (is (= 34 (:posts numbers)))
            (is (= (count (all-utterances)) (:utterances numbers) (reduce + (vals (:kinds numbers)))))
            (is (= {:opening 34 :closing 34} (select-keys (:kinds numbers) [:opening :closing])))
            (is (= words (:words numbers)))
            (is (< (reduce + (map :words (:posts @series))) words)
                "more words are spoken than the posts hold, since a number is several words and a row names its columns")
            (is (= (/ words 9600.0) (:hours numbers)) "the hours are the words at 160 a minute")
            (is (< 3.5 (:hours numbers) 5.5))
            (doseq [line ["posts 34, scripts made 34, unchanged since the last run 0"
                          (str "utterances " (:utterances numbers) ": opening 34, heading " (:heading (:kinds numbers)))
                          (str "words to be spoken " words)
                          (str "hours at 160 words a minute " (format "%.2f" (:hours numbers)))
                          (str "longest utterance shown " (:longest numbers) " characters of at most 280")
                          (str "left out: 100 blocks of series navigation and 2 waiting placeholders, in post 31 "
                               "scorned-wilderness-patch-history and post 33 speedrun-com-raid-rules-explained")
                          (str "lexicon " (count @lexicon) " words: ")
                          "script holds 34 scripts, "]]
              (is (str/includes? printed line) line))))))
    (testing "without a manifest the stage says in one sentence what to run"
      (binding [common/*build-dir* (str (fs/path @scratch "stage" "empty-build"))]
        (is (= "publish/build/manifest.edn is not written yet. Run bb guide:manifest first."
               (try (script/make!) (catch clojure.lang.ExceptionInfo e (ex-message e)))))))))

(deftest a-stop-ends-the-task-with-one-sentence-and-1
  (let [program (str "(require 'guide.script)"
                     "(with-redefs [guide.script/make! (fn [] (throw (ex-info \"joy/22-sunbeam.md line 44: a moonbeam\" {:stop true})))]"
                     "  (guide.script/-main))")
        answer  (common/run-command [bb "-cp" (common/in-root "publish" "src") "-e" program])]
    (is (= 1 (:exit answer)))
    (is (= "joy/22-sunbeam.md line 44: a moonbeam\n" (:err answer)))
    (is (= "" (:out answer)))))

(deftest the-scripts-on-disk-are-the-manifest-as-it-is-now
  (if (and (fs/exists? (common/manifest-file)) (fs/exists? (common/build-path "script")))
    (let [held (common/manifest)]
      (doseq [post (:posts held)]
        (is (true? (= (common/edn-text (script/script-of held post @lexicon))
                      (common/read-text (common/script-file (:slug post)))))
            (str "publish/build/script/" (:slug post) ".edn is older than the manifest, the lexicon or the stage; bb guide:script writes it again")))
      (is (= (set (map :slug (:posts held)))
             (set (map #(str/replace (fs/file-name %) #"\.edn$" "") (fs/glob (common/build-path "script") "*.edn"))))
          "the folder holds one script for each post and no other"))
    (println "publish/build/script is not written yet, so it was not compared")))
