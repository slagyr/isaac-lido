(ns isaac.lido.ui.actions-spec
  (:require [isaac.lido.ui.actions :as sut]
            [speclj.core #?(:clj :refer :cljs :refer-macros) [describe it should=]]))

(describe "page actions"

  (it "starts with no chats and an empty draft"
    (should= {:chats [] :current nil :messages [] :draft "" :token nil :token-draft "" :auth-message nil} sut/initial-state))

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
    (should= sut/initial-state (sut/apply-action sut/initial-state [:marigold/unknown] {}))))
