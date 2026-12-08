(ns isaac.lido.ui.actions-spec
  (:require [isaac.lido.ui.actions :as sut]
            [speclj.core #?(:clj :refer :cljs :refer-macros) [describe it should= should-not]]))

(describe "account menu"
  (it "toggles and closes when settings opens or the user signs out"
    (let [open (sut/apply-action sut/initial-state [:user-menu/toggle] {})]
      (should= true (:user-menu-open? open))
      (should= false (:user-menu-open? (sut/apply-action open [:user-menu/close] {})))
      (should= false (:user-menu-open? (sut/apply-action open [:settings/open] {})))
      (should= false (:user-menu-open? (sut/apply-action open [:sign-out] {})))))
  (it "loads host branding and clears it when absent"
    (let [branded (sut/apply-action sut/initial-state [:settings/loaded]
                                    {:value {:text {:title "Beacon"} :icon "/lido/icon" :colors {"accent" "red"}}})]
      (should= "/lido/icon" (:icon branded))
      (should= {"accent" "red"} (:colors branded))
      (should= nil (:icon (sut/apply-action branded [:settings/loaded] {:value {}})))))
)

(describe "page actions"

  (it "dates the reader's message with the page clock"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:time/tick] {:value 1796673480000})
                    (sut/apply-action [:draft/set] {:value "Ahoy"})
                    (sut/apply-action [:session/open "beacon"] {})
                    (sut/apply-action [:message/send] {}))]
      (should= "2026-12-07T19:58:00Z" (get-in state [:messages 0 :at]))))

  (it "dates messages from their own stream event, not a later turn-end"
    (let [state (-> (assoc sut/initial-state :current "beacon")
                    (sut/apply-action [:stream/event] {:value {:type "chatter" :session "beacon" :text "Lit"
                                                                  :at "2026-12-07T19:58:00Z"}})
                    (sut/apply-action [:stream/event] {:value {:type "reply" :session "beacon" :text "Lit"
                                                                  :at "2026-12-07T19:59:00Z"}})
                    (sut/apply-action [:stream/event] {:value {:type "turn-end" :session "beacon"
                                                                  :at "2026-12-07T20:00:00Z"}}))]
      (should= "2026-12-07T19:59:00Z" (get-in state [:messages 0 :at]))))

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

  (it "settles chatter when a tool call follows it, so no finished bubble keeps a caret"
    (let [event (fn [state value] (sut/apply-action state [:stream/event] {:value (assoc value :session "beacon")}))
          state (-> (assoc sut/initial-state :current "beacon" :busy? true)
                    (event {:type "chatter" :text "Checking the patch."})
                    (event {:type "tool-call" :id "1" :tool "exec"})
                    (event {:type "chatter" :text "Testing a three-way apply."}))
          ended (-> state
                    (event {:type "tool-call" :id "2" :tool "exec"})
                    (event {:type "error" :text "Model refused"})
                    (event {:type "turn-end"}))]
      (should-not (get-in state [:messages 0 :pending?]))
      (should= true (:pending? (last (:messages state))))
      (should-not (some :pending? (:messages ended)))))

  (it "keeps the latest model on the page and marks the settled reply"
    (let [state (-> (assoc sut/initial-state :current "beacon")
                    (sut/apply-action [:stream/event] {:value {:type "reply" :session "beacon" :text "Lit"}})
                    (sut/apply-action [:stream/event] {:value {:type "turn-end" :session "beacon"
                                                                :model "echo" :dispatch "routed" :reason "a plain question"}}))]
      (should= "echo" (:last-model state))
      (should= {:role :assistant :text "Lit" :model "echo" :reason "a plain question"}
               (last (:messages state)))))

  (it "does not attach a reason to a dispatcher fallback"
    (let [state (-> (assoc sut/initial-state :current "beacon")
                    (sut/apply-action [:stream/event] {:value {:type "reply" :session "beacon" :text "Lit"}})
                    (sut/apply-action [:stream/event] {:value {:type "turn-end" :session "beacon"
                                                                :model "echo" :dispatch "timeout" :reason "not routed"}}))]
      (should= {:role :assistant :text "Lit" :model "echo"} (last (:messages state)))))

  (it "shows a tool chip and displays failures from the stream"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:session/open "beacon"] {})
                    (sut/apply-action [:stream/event] {:value {:type "tool-call" :session "beacon" :tool "fs__grep"}})
                    (sut/apply-action [:stream/event] {:value {:type "error" :session "beacon" :text "No model"}}))]
      (should= "fs__grep" (get-in state [:messages 0 :text]))
      (should= "No model" (get-in state [:messages 1 :text]))))

  (it "keeps the dispatch ack for this turn only and ignores unknown bulletins"
    (let [base (assoc sut/initial-state :current "beacon" :busy? true)
          ack (sut/apply-action base [:stream/event] {:value {:type "bulletin" :session "beacon"
                                                            :kind "dispatch/ack" :text "On it."}})]
      (should= [{:role :ack :text "On it."}] (:messages ack))
      (should= "On it." (:ack ack))
      (should= ack (sut/apply-action ack [:stream/event] {:value {:type "bulletin" :session "beacon"
                                                                 :kind "other" :text "No"}}))
      (should= nil (:ack (sut/apply-action ack [:stream/event] {:value {:type "reply" :session "beacon"
                                                                     :text "Ready"}})))
      (should= nil (:ack (sut/apply-action (assoc ack :draft "Again" :busy? false) [:message/send] {})))))

  (it "shows compaction start and failure but not success or other bulletins"
    (let [base (assoc sut/initial-state :current "beacon")
          event (fn [state kind text] (sut/apply-action state [:stream/event]
                                                   {:value {:type "bulletin" :session "beacon"
                                                            :kind kind :text text}}))
          state (-> base
                    (event "compaction/start" nil)
                    (event "compaction/success" nil)
                    (event "compaction/failure" "Could not compact")
                    (event "recall/injected" "Hidden"))]
      (should= [{:role :note :text "Tidying up my notes…"}
                {:role :note :text "Could not compact"}] (:messages state))
      (should= base (event base "compaction/failure" nil))))

  (it "edits the selected session title and updates its sidebar label after saving"
    (let [initial (assoc sut/initial-state :current "beacon" :sessions [{:id "beacon" :label "hello"}])
          editing (sut/apply-action initial [:title/edit] {})
          drafted (sut/apply-action editing [:title/draft] {:value "Beacon watch"})
          saved (sut/apply-action drafted [:title/saved] {:value {:id "beacon" :title "Beacon watch" :label "Beacon watch"}})]
      (should= "" (:title-draft editing))
      (should= "Beacon watch" (:title-draft drafted))
      (should= false (:title-editing? saved))
      (should= "Beacon watch" (get-in saved [:sessions 0 :label]))
      (should= "Beacon watch" (:session-label saved))
      (should= "Beacon watch" (:session-title saved))))

  (it "Escape cancels the edit without saving and a new session cannot edit"
    (let [initial (assoc sut/initial-state :current "beacon" :session-title "Before")
          editing (sut/apply-action initial [:title/edit] {})]
      (should= "Before" (:title-draft editing))
      (should= false (:title-editing? (sut/apply-action editing [:title/cancel] {})))
      (should= nil (:title-editing? (sut/apply-action sut/initial-state [:title/edit] {})))))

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

  (it "prepends older history without disturbing newer messages and resets history on reopen"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:session/open "beacon"] {})
                    (sut/apply-action [:session/loaded] {:value {:messages [{:role "user" :text "new"}] :before 3}})
                    (sut/apply-action [:session/history-loading] {})
                    (sut/apply-action [:session/history-loaded] {:value {:messages [{:role "user" :text "old"}] :before nil}}))]
      (should= ["old" "new"] (mapv :text (:messages state)))
      (should= nil (:session/before state))
      (should= false (:session/history-loading? state))
      (should= [] (:messages (sut/apply-action state [:session/open "beacon"] {})))))

  (it "new session is added to the top and opened"
    (let [state (sut/apply-action (assoc sut/initial-state :sessions [{:id "old"}])
                                  [:session/created] {:value {:id "new" :title "Beacon"}})]
      (should= "new" (:current state))
      (should= "new" (get-in state [:sessions 0 :id]))))

  (it "opens one crew, stores its sessions and closes it on a second click"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:crew/open "cordelia"] {})
                    (sut/apply-action [:crew-sessions/loaded] {:value {:crew "cordelia" :sessions [{:id "beacon"}] :more true}})
                    (sut/apply-action [:crew/open "atticus"] {}))]
      (should= "atticus" (:open-crew state))
      (should= "beacon" (get-in state [:crew-sessions "cordelia" :sessions 0 :id]))
      (should= nil (:open-crew (sut/apply-action state [:crew/open "atticus"] {})))))

  (it "places the reader's preferred crew first, then the host default when cleared"
    (let [loaded (sut/apply-action sut/initial-state [:crews/loaded]
                                   {:value {:crews ["cordelia" "atticus" "bramble"] :default "cordelia"}})
          preferred (sut/apply-action loaded [:settings/crew] {:value "atticus"})]
      (should= ["atticus" "cordelia" "bramble"] (:crews preferred))
      (should= ["cordelia" "atticus" "bramble"] (:crews (sut/apply-action preferred [:settings/crew] {:value ""})))
      (should= ["atticus" "cordelia" "bramble"]
               (:crews (sut/apply-action (assoc sut/initial-state :preferred-crew "atticus") [:crews/loaded]
                                         {:value {:crews ["cordelia" "atticus" "bramble"] :default "cordelia"}})))))

  (it "starts with the chosen crew or the reader default, falling back to the host"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:crews/loaded] {:value {:crews ["cordelia" "atticus"] :default "cordelia"}})
                    (sut/apply-action [:session/new "atticus"] {}))]
      (should= "atticus" (:new-crew state))
      (should= "cordelia" (:new-crew (sut/apply-action state [:session/new] {})))
      (should= "atticus" (:new-crew (sut/apply-action (assoc state :preferred-crew "atticus") [:session/new] {})))))

  (it "searching replaces results and clearing restores Lido sessions"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:sessions/loaded] {:value [{:id "beacon"}]})
                    (sut/apply-action [:search/set] {:value "harbor"})
                    (sut/apply-action [:sessions/loaded] {:value [{:id "harbor"}]}))]
      (should= "harbor" (:search state))
      (should= "harbor" (get-in state [:sessions 0 :id]))
      (should= "" (:search (sut/apply-action state [:search/set] {:value ""})))))

  (it "sends without an open session and recalls the last sent prompt"
    (let [sent (-> sut/initial-state
                   (sut/apply-action [:crews/loaded] {:value {:crews ["cordelia"] :default "cordelia"}})
                   (sut/apply-action [:draft/set] {:value "Ahoy"})
                   (sut/apply-action [:message/send] {}))]
      (should= "Ahoy" (:last-sent sent))
      (should= "" (:draft sent))
      (should= "Ahoy" (:draft (sut/apply-action sent [:draft/recall] {})))))

  (it "holds a crew pick and restores the host default if the saved crew is unavailable"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:crews/loaded] {:value {:crews ["cordelia" "atticus"] :default "cordelia"}})
                    (sut/apply-action [:crew/pick] {:value "atticus"}))]
      (should= "atticus" (:new-crew state))
      (should= "atticus" (:new-crew (sut/apply-action state [:crews/loaded]
                                     {:value {:crews ["cordelia" "atticus"] :default "cordelia"}})))
      (should= "cordelia" (:new-crew (sut/apply-action state [:crews/loaded]
                                      {:value {:crews ["cordelia"] :default "cordelia"}})))))

  (it "selects the host default when a saved crew is cleared in settings"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:crews/loaded] {:value {:crews ["cordelia" "atticus"] :default "cordelia"}})
                    (sut/apply-action [:settings/crew] {:value "atticus"})
                    (sut/apply-action [:settings/crew] {:value ""}))]
      (should= nil (:preferred-crew state))
      (should= "cordelia" (:new-crew state))))

  (it "pairs running tools by id and opens errors by default"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:session/open "beacon"] {})
                    (sut/apply-action [:stream/event] {:value {:type "tool-call" :session "beacon" :id "a"
                                                               :tool "fs__grep" :summary "grep lettuce"}})
                    (sut/apply-action [:stream/event] {:value {:type "tool-result" :session "beacon" :id "a"
                                                               :status "error" :result "not found"}}))]
      (should= {:role :tool :text "fs__grep" :id "a" :tool "fs__grep" :summary "grep lettuce" :status "error"
                :result "not found" :open? true} (first (:messages state)))
      (should= false (:open? (first (:messages (sut/apply-action state [:tool/toggle "a"] {})))))))

  (it "defaults the new session's crew from the server"
    (should= "cordelia" (:new-crew (sut/apply-action sut/initial-state [:crews/loaded]
                                                    {:value {:crews ["cordelia"] :default "cordelia"}}))))
)

(describe "slash command menu and results"
  (it "keeps commands by session and crew and ranks exact and prefix matches"
    (let [commands [{:name "statue" :description "Statue"} {:name "status" :description "Status"}
                    {:name "start" :description "Start"}]
          state (-> (assoc sut/initial-state :current "beacon" :session-crew "cordelia")
                    (sut/apply-action [:commands/loaded] {:value {:commands commands}})
                    (sut/apply-action [:draft/set] {:value "/sta"}))]
      (should= ["start" "statue" "status"] (mapv :name (sut/command-matches state)))
      (should= ["status"] (mapv :name (sut/command-matches (assoc state :draft "/status"))))
      (should= [] (sut/command-matches (assoc state :draft "/status now")))
      (should= "/start " (:draft (sut/apply-action state [:command/pick] {})))
      (should= nil (:command-menu-index (sut/apply-action state [:command/close] {})))
      (should= commands (get-in state [:commands "beacon"]))
      (should= [] (sut/command-matches (assoc state :current "other" :session-crew "other")))))
  (it "shows a command result without chatter, thinking, or an ack"
    (let [state (-> (assoc sut/initial-state :current "beacon" :busy? true)
                    (sut/apply-action [:stream/event] {:value {:type "command" :session "beacon"
                                                               :command "model" :text "echo"}})
                    (sut/apply-action [:stream/event] {:value {:type "turn-end" :session "beacon"}}))]
      (should= [{:role :command :command "model" :text "echo"}] (:messages state))
      (should= false (:busy? state))
      (should= nil (:ack state)))))

(describe "page URLs"
  (it "opens a session with an encoded id, a crew's new page, or home"
    (let [state (assoc sut/initial-state :host-crew "cordelia")]
      (should= "beacon/42" (:current (sut/apply-action state [:route/changed "/lido/sessions/beacon%2F42"] {})))
      (should= "atticus" (:new-crew (sut/apply-action state [:route/changed "/lido/crews/atticus/new"] {})))
      (should= nil (:current (sut/apply-action (assoc state :current "beacon") [:route/changed "/lido"] {})))
      (should= nil (:current (sut/apply-action (assoc state :current "beacon") [:route/changed "/other"] {})))))
  (it "shows a missing session rather than an empty transcript"
    (let [state (sut/apply-action (assoc sut/initial-state :current "gone") [:session/not-found "gone"] {})]
      (should= "gone" (:session/not-found state))
      (should= nil (:current state)))))
