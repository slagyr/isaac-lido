(ns isaac.lido.ui.views-spec
  (:require [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.views :as sut]
            [speclj.core #?(:clj :refer :cljs :refer-macros) [describe context it should should= should-contain should-not]]))

(defn- find-first
  "First hiccup node whose tag keyword starts with `tag-prefix` (e.g. :button)."
  [tag-prefix tree]
  (->> (tree-seq vector? seq tree)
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

    (it "keeps Send disabled until Lido is connected to Isaac"
      (let [button (find-first :button (sut/composer (assoc actions/initial-state :draft "Ahoy")))]
        (should (get-in button [1 :disabled])))))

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
        (should-contain "Sign out" (texts tree)))))  (it "choosing a session is an event and New chat opens a form"
    (let [tree (sut/session-list {:sessions [{:id "lido-one" :title "Beacon"}]})
          item (->> (tree-seq #(or (vector? %) (seq? %)) seq tree)
                    (filter #(and (vector? %) (= "lido-one" (:replicant/key (second %))))) first)
          button (find-first :button tree)]
      (should= [[:session/open "lido-one"]] (get-in item [1 :on :click]))
      (should= [[:new-session/show]] (get-in button [1 :on :click]))))

  (it "shows a search box and a crew picker, without asking for a title"
    (let [tree (sut/session-list {:sessions [] :new-session? true :crews ["atticus" "cordelia"] :new-crew "cordelia"})]
      (should (find-first :select tree))
      (should-not (some #{"Title"} (texts tree)))
      (should-contain "cordelia" (texts tree))
      (should= [[:search/set]] (get-in (find-first :input tree) [1 :on :input]))))
)
