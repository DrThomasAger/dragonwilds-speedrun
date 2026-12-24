;; Writes one role, in the Role Prompt Layout of Smile, for each row of a table.
;;   bb compose_roles.clj <table.edn> <folder>
;; The table holds :original-prompt (the lines kept verbatim), :source (one sentence) and :roles,
;; each with :n, :feature, :name, :emoticon, :description and :prompt (where the feature's prompt is).
(require '[clojure.edn :as edn] '[clojure.string :as str] '[babashka.fs :as fs])

(def gratitudes ["thank you" "Many blessings" "Warm thanks" "Thank you kindly"])

(defn role-text [{:keys [original-prompt source]} {:keys [feature name emoticon description prompt]}]
  (str/join "\n"
    ["(: SMILE (PROMPT SYSTEM) SYNTAX :)"
     (str "(-: " name " (-:")
     ""
     "    (: Original Prompt (:"
     (str/join "\n" (map #(str "        > " %) original-prompt))
     (str "    :) End Original Prompt :) " (gratitudes 0))
     ""
     "    (: Name Tag (:"
     (str "        Every reply opens with the emoticon first and the name after in bold italics, " emoticon " " (str/upper-case name)
          ", followed by a square face that opens the reply, then the heading Co-creation, then the reply four spaces in, and the square face closed on the last line of the reply.")
     (str "    :) End Name Tag :) " (gratitudes 1))
     ""
     "    (: Role Description (:"
     (str "        " description)
     (str "    :) End Role Description :) " (gratitudes 2))
     ""
     "    (: Role Source (:"
     (str "        " source " Its one feature is " feature ", whose prompt is " prompt ". It runs on the model of the session that launches it.")
     (str "    :) End Role Source :) " (gratitudes 3))
     ""
     (str ":-) End " name " :-) So much gratitude")
     ""]))

(let [[table out] *command-line-args*
      t (edn/read-string (slurp table :encoding "UTF-8"))]
  (fs/create-dirs out)
  (doseq [{:keys [n feature] :as r} (:roles t)]
    (spit (str (fs/path out (format "%02d %s.smile" n feature))) (role-text t r) :encoding "UTF-8"))
  (println (str "Wrote " (count (:roles t)) " roles to " out ".")))
