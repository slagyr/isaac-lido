(ns isaac.lido.ui.actions
  "The page's state transitions. Replicant hands every event to one dispatch
   function as data ([:draft/set], …); this namespace turns each action into
   the next state, as a pure function.")

(def initial-state {:chats [] :current nil :messages [] :draft "" :token nil :token-draft "" :auth-message nil
                    :crews [] :new-crew nil :new-title "" :new-chat? false})

(defn apply-action
  "Next state for `action` (a vector like [:draft/set]). `event` carries what
   the dispatcher read off the DOM event, e.g. {:value \"…\"}."
  [state [action & _args] {:keys [value]}]
  (case action
    :draft/set (assoc state :draft (or value ""))
    :chats/loaded (assoc state :chats (or value []))
    :crews/loaded (assoc state :crews (:crews value) :new-crew (:default value))
    :chat/open (assoc state :current (or (first _args) value) :messages [])
    :chat/loaded (assoc state :messages (:messages value))
    :chat/created (-> state (update :chats #(into [value] %)) (assoc :current (:id value) :messages [] :new-chat? false :new-title ""))
    :new-chat/show (assoc state :new-chat? true)
    :new-chat/hide (assoc state :new-chat? false)
    :new-chat/title (assoc state :new-title (or value ""))
    :new-chat/crew (assoc state :new-crew value)
    :token/draft (assoc state :token-draft (or value ""))
    :sign-in/submit (if (seq (:token-draft state))
                      (assoc state :token (:token-draft state) :auth-message nil :token-draft "")
                      state)
    :sign-out (assoc state :token nil :token-draft "" :auth-message nil)
    :auth/rejected (assoc state :token nil :token-draft "" :auth-message "That token was refused.")
    state))
