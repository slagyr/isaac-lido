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

  (context "chat list"

    (it "says there are no chats yet"
      (should-contain "No chats yet." (texts (sut/chat-list actions/initial-state))))

    (it "lists chats by title, marking the current one"
      (let [tree (sut/chat-list {:chats [{:id "zc-1" :title "Star charts"} {:id "zc-2" :title nil}] :current "zc-2"})]
        (should-contain "Star charts" (texts tree))
        (should-contain "Untitled" (texts tree))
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
    (it "asks for a token without exposing the chats or widgets"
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

    (it "lays out chats, the conversation and the widgets"
      (let [tree (sut/page (assoc actions/initial-state :token "phone-secret") [{:id :marigold/beacon :title "Beacon" :view [:p "Lit"]}])]
        (should= :div.lido (first tree))
        (should-contain "No chats yet." (texts tree))
        (should-contain "Beacon" (texts tree))
        (should-contain "Sign out" (texts tree)))))  (it "choosing a chat is an event and New chat opens a form"
    (let [tree (sut/chat-list {:chats [{:id "lido-one" :title "Beacon"}]})
          item (->> (tree-seq #(or (vector? %) (seq? %)) seq tree)
                    (filter #(and (vector? %) (= "lido-one" (:replicant/key (second %))))) first)
          button (find-first :button tree)]
      (should= [[:chat/open "lido-one"]] (get-in item [1 :on :click]))
      (should= [[:new-chat/show]] (get-in button [1 :on :click]))))

  (it "shows a crew picker and a title field for a new chat"
    (let [tree (sut/chat-list {:chats [] :new-chat? true :crews ["atticus" "cordelia"] :new-crew "cordelia"})]
      (should (find-first :select tree))
      (should (find-first :input tree))
      (should-contain "cordelia" (texts tree))))
)
