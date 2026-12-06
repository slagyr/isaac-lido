(ns isaac.lido.ui.actions
  "The page's state transitions. Replicant hands every event to one dispatch
   function as data ([:draft/set], …); this namespace turns each action into
   the next state, as a pure function.")

(defn- stream-event [state {:keys [type session text tool]}]
  (if (not= session (:current state))
    state
    (case type
      "turn-start" (assoc state :busy? true)
      "chatter" (if (and (:pending? (last (:messages state))) (:busy? state))
                    (update-in state [:messages (dec (count (:messages state))) :text] str text)
                    (update state :messages conj {:role :assistant :text text :pending? true}))
      "tool-call" (update state :messages conj {:role :tool :text tool})
      "reply" (if (:pending? (last (:messages state)))
                  (update state :messages (fn [messages] (conj (pop messages) {:role :assistant :text text})))
                  (update state :messages conj {:role :assistant :text text}))
      "error" (update state :messages conj {:role :error :text text})
      "turn-end" (assoc state :busy? false)
      state)))

(def initial-state {:sessions [] :current nil :messages [] :draft "" :token nil :token-draft "" :auth-message nil
                    :crews [] :new-crew nil :new-title "" :new-session? false})

(defn apply-action
  "Next state for `action` (a vector like [:draft/set]). `event` carries what
   the dispatcher read off the DOM event, e.g. {:value \"…\"}."
  [state [action & _args] {:keys [value]}]
  (case action
    :draft/set (assoc state :draft (or value ""))
    :message/send (if (and (:current state) (seq (:draft state)))
                    (-> state (update :messages conj {:role :user :text (:draft state)})
                        (assoc :draft "" :busy? true :started? true)) state)
    :stream/event (stream-event state value)
    :sessions/loaded (assoc state :sessions (or value []))
    :crews/loaded (assoc state :crews (:crews value) :new-crew (:default value))
    :session/open (assoc state :current (or (first _args) value) :messages [])
    :session/loaded (assoc state :messages (:messages value))
    :session/created (-> state (update :sessions #(into [value] %)) (assoc :current (:id value) :messages [] :new-session? false :new-title ""))
    :new-session/show (assoc state :new-session? true)
    :new-session/hide (assoc state :new-session? false)
    :new-session/title (assoc state :new-title (or value ""))
    :new-session/crew (assoc state :new-crew value)
    :token/draft (assoc state :token-draft (or value ""))
    :sign-in/submit (if (seq (:token-draft state))
                      (assoc state :token (:token-draft state) :auth-message nil :token-draft "")
                      state)
    :sign-out (assoc state :token nil :token-draft "" :auth-message nil)
    :auth/rejected (assoc state :token nil :token-draft "" :auth-message "That token was refused.")
    state))
