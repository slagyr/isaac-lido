(ns isaac.lido.ui.views-spec
  (:require [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.views :as sut]
            [speclj.core #?(:clj :refer :cljs :refer-macros) [describe context it should should= should-contain should-not]]))

(defn- find-first
  "First hiccup node whose tag keyword starts with `tag-prefix` (e.g. :button)."
  [tag-prefix tree]
  (->> (tree-seq #(or (vector? %) (seq? %)) seq tree)
       (filter #(and (vector? %) (keyword? (first %))
                     (.startsWith (name (first %)) (name tag-prefix))))
       first))

(defn- texts [tree]
  (->> (tree-seq #(or (vector? %) (seq? %)) seq tree) (filter string?)))

(describe "page views"

  (context "session list"

    (it "says there are no sessions yet"
      (should-contain "No sessions yet." (texts (sut/session-list actions/initial-state))))

    (it "lists sessions by title, marking the current one"
      (let [tree (sut/session-list {:sessions [{:id "zc-1" :label "Star charts" :crew "cordelia"} {:id "zc-2" :label "New session" :crew "atticus"}] :current "zc-2"})]
        (should-contain "Star charts" (texts tree))
        (should-contain "New session" (texts tree))
        (should-contain "atticus" (texts tree))
        (should= "current" (-> (filter #(and (vector? %) (= "zc-2" (:replicant/key (second %))))
                                       (tree-seq #(or (vector? %) (seq? %)) seq tree))
                               first second :class)))))

  (context "composer"

    (it "wires typing to :draft/set, as data"
      (let [textarea (find-first :textarea (sut/composer actions/initial-state))]
        (should= [[:draft/set]] (get-in textarea [1 :on :input]))))

    (it "keeps the composer enabled without a session"
      (let [textarea (find-first :textarea (sut/composer actions/initial-state))]
        (should-not (get-in textarea [1 :disabled])))))

  (it "shows the editable session label in the top bar"
    (let [state (assoc actions/initial-state :token "phone-secret" :current "beacon"
                       :session-label "hello" :session-crew "cordelia")
          label (find-first :span.session-label (sut/page state []))
          editor (find-first :input.session-label (sut/page (assoc state :title-editing? true :title-draft "Beacon") []))]
      (should= "hello" (last label))
      (should= "button" (get-in label [1 :role]))
      (should= "Beacon" (get-in editor [1 :value]))
      (should= [[:title/key]] (get-in editor [1 :on :keydown]))
      (should-not (find-first :span.session-label (sut/page (assoc state :current nil) [])))))

  (it "gives a crew the same palette color each time"
    (should= (sut/crew-color "cordelia") (sut/crew-color "cordelia"))
    (should= "var(--crew-5)" (sut/crew-color "cordelia"))
    (should= "var(--crew-1)" (sut/crew-color "atticus"))
    (should= "var(--crew-6)" (sut/crew-color "zane")))

  (it "shows a greeting, starter prompts and an enabled composer on an empty deck"
    (let [tree (sut/page (assoc actions/initial-state :token "phone-secret" :new-crew "cordelia") [])]
      (should-contain "Surprise me" (texts tree))
      (should-contain "Anything waiting on me?" (texts tree))
      (should= "Account" (get-in (find-first :button.account-button tree) [1 :aria-label]))
      (should-not (some #{"Send"} (texts (sut/composer actions/initial-state))))))

  (it "shows the account menu and host icon without a ship"
    (let [tree (sut/page (assoc actions/initial-state :token "phone-secret" :icon "/lido/icon"
                                :user-menu-open? true :current "beacon" :session-crew "cordelia") [])]
      (should= "Account" (get-in (find-first :button.account-button tree) [1 :aria-label]))
      (should (find-first :span.session-crew tree))
      (should-contain "Settings" (texts tree))
      (should-not (find-first :svg.ship tree))))

  (it "shows tool status and results in a card"
    (let [tree (sut/transcript {:open-runs #{"call-1" "1"} :messages [{:role :tool :id "call-1" :tool "fs__grep"
                                            :summary "grep lettuce" :status "error" :result "No matches" :open? true}]})]
      (should-contain "grep lettuce" (texts tree))
      (should-contain "No matches" (texts tree))
      (should-contain "✗" (texts tree))))

  (it "puts a copy control beside highlighted code, without adding text to the code"
    (let [tree (sut/transcript {:messages [{:role :assistant :text "```clojure\n(plant :beets)\n```"}]})]
      (should (find-first :div.code-block tree))
      (should= "Copy code" (get-in (find-first :button.copy-code tree) [1 :aria-label]))
      (should= "(plant :beets)" (apply str (texts (find-first :pre tree))))))

  (it "formats assistant replies without formatting the user's own words"
    (let [tree (sut/transcript {:messages [{:role :assistant :text "## Harvest"}
                                           {:role :user :text "## plain"}]})]
      (should (find-first :h2 tree))
      (should-contain "## plain" (texts tree))))

  (it "colors opened read results but keeps errors coral"
    (let [tree (sut/transcript {:open-runs #{"call-1" "1"} :messages [{:role :tool :id "1" :tool "fs__read" :status "ok"
                                            :result "(plant :beets)" :open? true}
                                           {:role :tool :id "2" :tool "fs__read" :status "error"
                                            :result "Failed :beets" :open? true}]})]
      (should (find-first :span.tok-keyword tree))
      (should-contain "Failed :beets" (texts tree))))

  (it "marks added and removed lines in an opened edit diff"
    (let [tree (sut/transcript {:open-runs #{"call-1" "1"} :messages [{:role :tool :id "1" :tool "fs__edit" :status "ok"
                                            :result "-old\n+new" :open? true}]})]
      (should (find-first :span.diff-removed tree))
      (should (find-first :span.diff-added tree))))

  (context "widgets"

    (it "renders each widget with its title"
      (let [tree (sut/widget-panel [{:id :marigold/beacon :title "Beacon" :view [:p "Lit"]}])]
        (should-contain "Beacon" (texts tree))
        (should-contain "Lit" (texts tree))))

    (it "renders nothing when no widgets are installed"
      (should-not (sut/widget-panel []))))

  (context "sign-in"
    (it "asks for a token without exposing the sessions or widgets"
      (let [tree (sut/page actions/initial-state [{:id :marigold/beacon :title "Beacon" :view [:p "Lit"]}])
            field (find-first :input tree)]
        (should= "password" (get-in field [1 :type]))
        (should-contain "Token" (texts tree))
        (should-contain "Sign in" (texts tree))
        (should-contain "isaac http auth mint <name> --scopes lido" (texts tree))
        (should-not (some #{"Beacon"} (texts tree)))))

    (it "shows the refusal message after a rejected token"
      (should-contain "That token was refused."
                      (texts (sut/page (assoc actions/initial-state :auth-message "That token was refused.") [])))))

  (context "page"

    (it "lays out sessions, the conversation and the widgets"
      (let [tree (sut/page (assoc actions/initial-state :token "phone-secret") [{:id :marigold/beacon :title "Beacon" :view [:p "Lit"]}])]
        (should= :div.lido (first tree))
        (should-contain "No sessions yet." (texts tree))
        (should-contain "Beacon" (texts tree))
        (should= "Account" (get-in (find-first :button.account-button tree) [1 :aria-label])))))  (it "choosing a session is an event and New chat returns to the deck"
    (let [tree (sut/session-list {:sessions [{:id "lido-one" :title "Beacon"}]})
          item (->> (tree-seq #(or (vector? %) (seq? %)) seq tree)
                    (filter #(and (vector? %) (= "lido-one" (:replicant/key (second %))))) first)
          button (find-first :button tree)]
      (should= [[:session/open "lido-one"]] (get-in item [1 :on :click]))
      (should= [[:session/close]] (get-in button [1 :on :click]))))

  (it "shows a search box and a crew picker in the composer, not a new-session form"
    (let [tree (sut/composer {:new-crew "cordelia" :crews ["atticus" "cordelia"] :picker? true})]
      (should-not (find-first :select tree))
      (should-contain "cordelia" (texts tree))
      (should (find-first :button tree))
      (should= [[:search/set]] (get-in (find-first :input (sut/session-list {:sessions []})) [1 :on :input]))))
)
