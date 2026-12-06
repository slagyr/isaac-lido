(ns isaac.lido.ui.actions-spec
  (:require [isaac.lido.ui.actions :as sut]
            [speclj.core #?(:clj :refer :cljs :refer-macros) [describe it should=]]))

(describe "page actions"

  (it "sends into an open session and grows a pending reply until turn end"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:session/open "beacon"] {})
                    (sut/apply-action [:draft/set] {:value "Ahoy"})
                    (sut/apply-action [:message/send] {}))]
      (should= "Ahoy" (get-in state [:messages 0 :text]))
      (should= true (:busy? state))
      (should= "Lit " (get-in (sut/apply-action state [:stream/event] {:value {:type "chatter" :session "beacon" :text "Lit "}}) [:messages 1 :text]))
      (should= false (:busy? (-> state
                                 (sut/apply-action [:stream/event] {:value {:type "reply" :session "beacon" :text "Lit"}})
                                 (sut/apply-action [:stream/event] {:value {:type "turn-end" :session "beacon"}}))))))

  (it "shows a tool chip and displays failures from the stream"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:session/open "beacon"] {})
                    (sut/apply-action [:stream/event] {:value {:type "tool-call" :session "beacon" :tool "fs__grep"}})
                    (sut/apply-action [:stream/event] {:value {:type "error" :session "beacon" :text "No model"}}))]
      (should= "fs__grep" (get-in state [:messages 0 :text]))
      (should= "No model" (get-in state [:messages 1 :text]))))

  (it "starts with no sessions and an empty draft"
    (should= [] (:sessions sut/initial-state))
    (should= "" (:draft sut/initial-state)))

  (it ":draft/set takes the input's value"
    (should= "Ahoy" (:draft (sut/apply-action sut/initial-state [:draft/set] {:value "Ahoy"}))))

  (it ":draft/set treats a missing value as empty"
    (should= "" (:draft (sut/apply-action (assoc sut/initial-state :draft "x") [:draft/set] {}))))

  (it "drafts and signs in with a token"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:token/draft] {:value "phone-secret"})
                    (sut/apply-action [:sign-in/submit] {}))]
      (should= "phone-secret" (:token state))
      (should= nil (:auth-message state))))

  (it "signs out and forgets the token"
    (should= nil (:token (sut/apply-action (assoc sut/initial-state :token "phone-secret") [:sign-out] {}))))

  (it "rejects a token and shows why"
    (let [state (sut/apply-action (assoc sut/initial-state :token "bad") [:auth/rejected] {})]
      (should= nil (:token state))
      (should= "That token was refused." (:auth-message state))))

  (it "an unknown action leaves the state alone"
    (should= sut/initial-state (sut/apply-action sut/initial-state [:marigold/unknown] {})))  (it "loads sessions and chooses a conversation"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:sessions/loaded] {:value [{:id "lido-one" :title "Beacon"}]})
                    (sut/apply-action [:session/open] {:value "lido-one"})
                    (sut/apply-action [:session/loaded] {:value {:messages [{:role "user" :text "Lit?"}]}}))]
      (should= "lido-one" (:current state))
      (should= [{:role "user" :text "Lit?"}] (:messages state))))

  (it "new session is added to the top and opened"
    (let [state (sut/apply-action (assoc sut/initial-state :sessions [{:id "old"}])
                                  [:session/created] {:value {:id "new" :title "Beacon"}})]
      (should= "new" (:current state))
      (should= "new" (get-in state [:sessions 0 :id]))))

  (it "searching replaces results and clearing restores Lido sessions"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:sessions/loaded] {:value [{:id "beacon"}]})
                    (sut/apply-action [:search/set] {:value "harbor"})
                    (sut/apply-action [:sessions/loaded] {:value [{:id "harbor"}]}))]
      (should= "harbor" (:search state))
      (should= "harbor" (get-in state [:sessions 0 :id]))
      (should= "" (:search (sut/apply-action state [:search/set] {:value ""})))))

  (it "defaults the new session's crew from the server"
    (should= "cordelia" (:new-crew (sut/apply-action sut/initial-state [:crews/loaded]
                                                    {:value {:crews ["cordelia"] :default "cordelia"}}))))
)
