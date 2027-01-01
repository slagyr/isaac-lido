(ns isaac.lido.ui.actions-spec
  (:require [isaac.lido.ui.actions :as sut]
            [speclj.core #?(:clj :refer :cljs :refer-macros) [describe it should= should-not should-contain]]))

(describe "flash"
  (it "shows a note and clears it only when it is still the newest"
    (let [first-note (sut/apply-action sut/initial-state [:flash/show] {:value {:id 1 :text "Copied to clipboard"}})
          second-note (sut/apply-action first-note [:flash/show] {:value {:id 2 :text "Copied to clipboard"}})]
      (should= "Copied to clipboard" (get-in first-note [:flash :text]))
      (should= nil (:flash (sut/apply-action first-note [:flash/clear 1] {})))
      (should= 2 (get-in (sut/apply-action second-note [:flash/clear 1] {}) [:flash :id])))))

(describe "tool rows from history"
  (it "open and settle by id though history names the role with a string"
    (let [state (assoc sut/initial-state :messages [{:role "tool" :id "a" :tool "exec" :summary "ls"}
                                                    {:role "tool" :id "b" :tool "exec" :summary "pwd"}])
          toggled (sut/apply-action state [:tool/toggle "a"] {})]
      (should= [true nil] (mapv :open? (:messages toggled))))))

(defn- working []
  (-> (assoc sut/initial-state :token "t" :current "beacon" :messages [] :draft "First")
      (sut/apply-action [:message/send] {})))

(defn- turn [state type]
  (sut/apply-action state [:stream/event] {:value {:type type :session "beacon"}}))

(defn- queued []
  (sut/apply-action (assoc (turn (working) "turn-start") :draft "Second") [:message/send] {}))

(describe "sending while the crew works"
  (it "queues the prompt instead of refusing it"
    (let [state (queued)]
      (should= "" (:draft state))
      (should= [{:text "Second"}] (:queued state))
      (should= ["First"] (mapv :text (:messages state)))))
  (it "brings the queued prompt into the conversation when its turn starts"
    (let [next-turn (-> (queued) (turn "turn-end") (turn "turn-start"))]
      (should= [] (:queued next-turn))
      (should= ["First" "Second"] (mapv :text (:messages next-turn)))
      (should= true (:busy? next-turn))))
  (it "does not hand a queued prompt to the start of the page's own turn"
    (let [own-start (-> (sut/apply-action (assoc (working) :draft "Second") [:message/send] {}) (turn "turn-start"))]
      (should= [{:text "Second"}] (:queued own-start))
      (should= ["First"] (mapv :text (:messages own-start)))))
  (it "brings a queued prompt into the conversation when the running turn takes it in"
    (let [joined (sut/apply-action (queued) [:stream/event]
                                   {:value {:type "joined" :session "beacon" :id "m2" :text "Second" :sender "cordelia"}})
          again (sut/apply-action joined [:stream/event]
                                  {:value {:type "joined" :session "beacon" :id "m2" :text "Second" :sender "cordelia"}})]
      (should= [] (:queued joined))
      (should= ["First" "Second"] (mapv :text (:messages joined)))
      (should= "cordelia" (:sender (last (:messages joined))))
      (should= true (:busy? joined))
      (should= joined again)))
  (it "shows a joined message sent from another page without touching this page's queue"
    (let [joined (sut/apply-action (queued) [:stream/event]
                                   {:value {:type "joined" :session "beacon" :id "m2" :text "From the phone"}})]
      (should= [{:text "Second"}] (:queued joined))
      (should= ["First" "From the phone"] (mapv :text (:messages joined)))))
  (it "shows a message sent from another page and waits for its turn, which starts once"
    (let [open    (assoc sut/initial-state :current "beacon" :session-crew "cordelia" :now 1000)
          event   (fn [state value] (sut/apply-action state [:stream/event] {:value (assoc value :session "beacon")}))
          sent    (event open {:type "sent" :text "Ahoy" :sender "Ada" :sender-id "ada" :at "2026-10-01T10:00:00Z" :attachments [{:id "a1" :name "lamp.png"}]})
          started (event sent {:type "turn-start"})]
      (should= [{:role :user :text "Ahoy" :sender "Ada" :sender-id "ada" :at "2026-10-01T10:00:00Z" :attachments [{:id "a1" :name "lamp.png"}]}]
               (:messages sent))
      (should= true (:busy? sent))
      (should= 1000 (:turn-started-at sent))
      (should= (:messages sent) (:messages started))))
  (it "queues another page's message behind a running turn, and brings it in when its own turn starts"
    (let [event  (fn [state value] (sut/apply-action state [:stream/event] {:value (assoc value :session "beacon")}))
          waits  (event (queued) {:type "sent" :text "Third" :waits-for "turn" :attachments [{:id "a1"}]})
          ;; The turn has only just been asked for, so the server doesn't know of it yet; this page does.
          hasty  (event (queued) {:type "sent" :text "Third"})
          joins  (event (queued) {:type "sent" :text "Third" :waits-for "step"})
          second (-> waits (event {:type "turn-end"}) (event {:type "turn-start"}))]
      (should= [{:text "Second"} {:text "Third" :attachments [{:id "a1"}]}] (:queued waits))
      (should= [{:text "Second"} {:text "Third"}] (:queued hasty))
      (should= [{:text "Second" :joining? true} {:text "Third" :joining? true}] (:queued joins))
      (should= ["First" "Second"] (mapv :text (:messages second)))
      (should= [{:text "Third" :attachments [{:id "a1"}]}] (:queued second))))
  (it "leaves the draft and the reader's place alone when another page sends"
    (let [state (assoc sut/initial-state :current "beacon" :draft "Half a thou" :transcript/pinned? false)
          sent  (sut/apply-action state [:stream/event] {:value {:type "sent" :session "beacon" :text "Ahoy"}})]
      (should= "Half a thou" (:draft sent))
      (should= false (:transcript/pinned? sent))
      (should= true (:transcript/new-messages? sent))))
  (it "takes a queued slash command off the queue when its answer arrives"
    (let [state (sut/apply-action (assoc (turn (working) "turn-start") :draft "/model echo") [:message/send] {})
          answered (sut/apply-action state [:stream/event] {:value {:type "command" :session "beacon" :command "model" :text "echo"}})]
      (should= [] (:queued answered))
      (should= ["First" "/model echo" "echo"] (mapv :text (:messages answered)))))
  (it "drops queued prompts a reload finds in the transcript, and keeps those still waiting"
    (let [state (update (queued) :queued conj {:text "Third"})
          loaded (sut/apply-action state [:session/loaded]
                                   {:value {:id "beacon" :busy true :messages [{:role "user" :text "First"} {:role "user" :text "Second"}]}})]
      (should= [{:text "Third"}] (:queued loaded))))
  (it "keeps a queued prompt that only repeats an earlier message"
    (let [state (sut/apply-action (assoc (turn (working) "turn-start") :draft "First") [:message/send] {})
          reload (fn [texts] (:queued (sut/apply-action state [:session/loaded]
                                                       {:value {:id "beacon" :busy true :messages (mapv #(hash-map :role "user" :text %) texts)}})))]
      (should= [{:text "First"}] (reload ["First"]))
      (should= [{:text "First"}] (reload ["Later page"]))
      (should= [] (reload ["First" "First"]))))
  (it "sends what waits and what is typed to the running turn on Ctrl-Enter"
    (let [joined (sut/apply-action (assoc (queued) :draft "Third") [:message/send :join] {})]
      (should= "" (:draft joined))
      (should= [{:text "Second" :joining? true} {:text "Third" :joining? true}] (:queued joined))))
  (it "sends just what waits when nothing is typed"
    (should= [{:text "Second" :joining? true}] (:queued (sut/apply-action (queued) [:message/send :join] {})))
    (should= [{:text "Second" :joining? true}] (:queued (sut/apply-action (queued) [:queue/join "beacon"] {}))))
  (it "changes nothing on Ctrl-Enter with nothing typed and nothing waiting"
    (let [state (turn (working) "turn-start")]
      (should= state (sut/apply-action state [:message/send :join] {}))))
  (it "sends like Enter on Ctrl-Enter when no turn runs"
    (let [state (assoc sut/initial-state :token "t" :current "beacon" :messages [] :draft "First")]
      (should= (sut/apply-action state [:message/send] {}) (sut/apply-action state [:message/send :join] {}))))
  (it "lets a later message wait behind those already joining"
    (let [state (-> (queued) (sut/apply-action [:queue/join "beacon"] {}) (assoc :draft "Third")
                    (sut/apply-action [:message/send] {}))]
      (should= [{:text "Second" :joining? true} {:text "Third"}] (:queued state))))
  (it "goes back to waiting when the server never heard to join"
    (should= [{:text "Second"}] (:queued (-> (queued) (sut/apply-action [:queue/join "beacon"] {})
                                             (sut/apply-action [:queue/join-failed "beacon"] {})))))
  (it "shows what waits in a session it just opened"
    (let [opened (sut/apply-action (assoc sut/initial-state :token "t") [:session/open "beacon"] {})
          loaded (sut/apply-action opened [:session/loaded "beacon"]
                                   {:value {:id "beacon" :busy true :messages []
                                            :waiting [{:text "Second" :joining true} {:text "Third" :joining false}]}})]
      (should= [{:text "Second" :joining? true} {:text "Third"}] (:queued loaded))))
  (it "puts a queued prompt the server never took back in the composer"
    (let [failed (sut/apply-action (queued) [:message/failed "beacon"] {:value "Second"})]
      (should= [] (:queued failed))
      (should= "Second" (:draft failed))
      (should= true (:busy? failed)))))

(describe "a message the server never took"
  (it "leaves the conversation, stops the working line and goes back to the composer"
    (let [sent (-> (assoc sut/initial-state :token "t" :current "beacon" :messages [{:role "assistant" :text "Hi"}] :draft "Status?")
                   (sut/apply-action [:message/send] {}))
          failed (sut/apply-action sent [:message/failed "beacon"] {:value "Status?"})]
      (should= true (:busy? sent))
      (should= false (:busy? failed))
      (should= "Status?" (:draft failed))
      (should= [{:role "assistant" :text "Hi"}] (:messages failed))))
  (it "keeps what the composer already holds and finds the message's own pane"
    (let [state (sut/apply-action (assoc sut/initial-state :token "t")
                                  [:route/changed "/lido/sessions/harbor?panes=beacon,harbor&layout=2"] {})
          state (assoc-in state [:panes 0 :messages] [{:role :user :text "Status?"}])
          state (assoc-in state [:panes 0 :busy?] true)
          state (assoc-in state [:panes 0 :draft] "Next thought")
          failed (sut/apply-action state [:message/failed "beacon"] {:value "Status?"})]
      (should= [] (get-in failed [:panes 0 :messages]))
      (should= false (get-in failed [:panes 0 :busy?]))
      (should= "Next thought" (get-in failed [:panes 0 :draft]))
      (should= "harbor" (:current failed)))))

(describe "session loading"
  (it "marks a session loading until its page arrives"
    (let [opening (sut/apply-action (assoc sut/initial-state :token "t") [:session/open "beacon"] {})]
      (should= true (:session/loading? opening))
      (should= false (:session/loading? (sut/apply-action opening [:session/loaded] {:value {:messages []}})))
      (should= false (:session/loading? (sut/apply-action opening [:session/not-found "beacon"] {})))))
  (it "marks every pane a reload restores as loading"
    (let [state (sut/apply-action (assoc sut/initial-state :token "t")
                                  [:route/changed "/lido/sessions/harbor?panes=beacon,harbor&layout=2"] {})]
      (should= [true true] (mapv :session/loading? (:panes state))))))

(describe "account menu"
  (it "toggles and closes when settings opens or the user signs out"
    (let [open (sut/apply-action sut/initial-state [:user-menu/toggle] {})]
      (should= true (:user-menu-open? open))
      (should= false (:user-menu-open? (sut/apply-action open [:user-menu/close] {})))
      (should= false (:layout-menu? (sut/apply-action (assoc open :layout-menu? true) [:layout-menu/close] {})))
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

  (it "puts the turn's tokens on its final reply at turn end"
    (let [state (-> (assoc sut/initial-state :current "beacon")
                    (sut/apply-action [:stream/event] {:value {:type "reply" :session "beacon" :text "Lit"}})
                    (sut/apply-action [:stream/event] {:value {:type "turn-end" :session "beacon" :model "sprint" :tokens 18342}}))]
      (should= {:role :assistant :text "Lit" :model "sprint" :tokens 18342} (get-in state [:messages 0]))))

  (it "starts the turn's clock when the reader sends, and keeps it when the turn starts"
    (let [state (-> (assoc sut/initial-state :current "beacon" :draft "Lit?" :now 1000)
                    (sut/apply-action [:message/send] {})
                    (sut/apply-action [:time/tick] {:value 4000})
                    (sut/apply-action [:stream/event] {:value {:type "turn-start" :session "beacon"}}))]
      (should= 1000 (:turn-started-at state)))
    (let [state (-> (assoc sut/initial-state :current "beacon" :now 7000)
                    (sut/apply-action [:stream/event] {:value {:type "turn-start" :session "beacon"}}))]
      (should= 7000 (:turn-started-at state))))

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

  (it "tells a signed-in reader their sign-in expired when refused"
    (let [state (-> (assoc sut/initial-state :token "jwt" :current "beacon" :me {:method "lantern-staff"})
                    (sut/apply-action [:auth/rejected] {}))]
      (should= nil (:token state))
      (should= nil (:me state))
      (should= "Your sign-in has expired. Sign in again." (:auth-message state))))

  (it "calls a pasted token refused even when no person was loaded"
    (let [state (-> (assoc sut/initial-state :token "bad")
                    (sut/apply-action [:auth/rejected] {}))]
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

(describe "split sessions"
  (it "fills unused recent sessions and focuses an added empty slot"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:sessions/loaded] {:value [{:id "a"} {:id "b"} {:id "c"}]})
                    (sut/apply-action [:session/open "b"] {})
                    (sut/apply-action [:layout/set 4] {}))]
      (should= ["b" "a" "c" nil] (mapv :current (:panes state)))
      (should= 3 (:focused state))))
  (it "keeps the focused pane on shrink and focuses an already visible session"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:sessions/loaded] {:value [{:id "a"} {:id "b"} {:id "c"}]})
                    (sut/apply-action [:session/open "a"] {})
                    (sut/apply-action [:layout/set 3] {})
                    (sut/apply-action [:pane/focus 2] {})
                    (sut/apply-action [:session/open "a"] {}))]
      (should= 0 (:focused state))
      (should= ["a" "b" "c"] (mapv :current (:panes state)))
      (should= 1 (:focused (sut/apply-action (sut/apply-action state [:pane/focus 2] {}) [:layout/set 2] {})))))
  (it "keeps each draft and stream independent"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:sessions/loaded] {:value [{:id "a"} {:id "b"}]})
                    (sut/apply-action [:session/open "a"] {})
                    (sut/apply-action [:layout/set 2] {})
                    (sut/apply-action [:draft/set] {:value "For A"})
                    (sut/apply-action [:stream/event] {:value {:session "b" :type "reply" :text "B reply"}})
                    (sut/apply-action [:pane/focus 1] {}))]
      (should= "B reply" (get-in state [:messages 0 :text]))
      (should= "" (:draft state))
      (should= "For A" (:draft (sut/apply-action state [:pane/focus 0] {})))))
  (it "restores blank slots and plain one-pane URL"
    (let [state (sut/apply-action sut/initial-state [:route/changed "/lido/sessions/b?panes=a,,b&layout=3"] {})]
      (should= ["a" nil "b"] (mapv :current (:panes state)))
      (should= 2 (:focused state))
      (should= "/lido/sessions/b?panes=a,,b&layout=3" (sut/page-url state))
      (should= "/lido/sessions/a" (sut/page-url (sut/apply-action state [:layout/set 1] {}))))))

(describe "pane transitions"
  (it "collapses a grid to a plain session without hidden panes"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:session/open "a"] {})
                    (sut/apply-action [:layout/set 2] {})
                    (sut/apply-action [:layout/set 1] {}))]
      (should= nil (:panes state))
      (should= "/lido/sessions/a" (sut/page-url state))))
  (it "replaces a focused pane without losing the other pane's busy draft and messages"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:session/open "a"] {})
                    (sut/apply-action [:layout/set 2] {})
                    (sut/apply-action [:pane/focus 0] {})
                    (sut/apply-action [:draft/set] {:value "A draft"})
                    (sut/apply-action [:pane/focus 1] {})
                    (sut/apply-action [:session/open "b"] {})
                    (sut/apply-action [:draft/set] {:value "B draft"})
                    (sut/apply-action [:message/send] {}))]
      (should= "B draft" (get-in state [:panes 1 :messages 0 :text]))
      (should= "A draft" (get-in state [:panes 0 :draft]))
      (should= true (get-in state [:panes 1 :busy?]))))
  (it "restores a plain session after leaving a grid"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:route/changed "/lido/sessions/b?panes=a,b&layout=2"] {})
                    (sut/apply-action [:route/changed "/lido/sessions/c"] {}))]
      (should= nil (:panes state))
      (should= "c" (:current state)))))

(describe "background pane updates"
  (it "loads a session into a different pane without changing the focused draft"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:sessions/loaded] {:value [{:id "a"} {:id "b"}]})
                    (sut/apply-action [:session/open "a"] {})
                    (sut/apply-action [:layout/set 2] {})
                    (sut/apply-action [:pane/focus 0] {})
                    (sut/apply-action [:draft/set] {:value "Keep this"})
                    (sut/apply-action [:session/pane-loaded "b"] {:value {:id "b" :crew "atticus"
                                                                             :messages [{:role :user :text "Hi"}]}}))]
      (should= "Keep this" (:draft state))
      (should= "Hi" (get-in state [:panes 1 :messages 0 :text]))))
  (it "loads all the panes from a URL and keeps a new-session crew"
    (let [state (sut/apply-action sut/initial-state
                                  [:route/changed "/lido/crews/atticus/new?panes=a,&layout=2"] {})]
      (should= ["a" nil] (mapv :current (:panes state)))
      (should= "atticus" (:new-crew state)))))

(describe "pane title and creation"
  (it "renames a non-focused session without changing the focused one"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:sessions/loaded] {:value [{:id "a" :label "A"} {:id "b" :label "B"}]})
                    (sut/apply-action [:session/open "a"] {})
                    (sut/apply-action [:layout/set 2] {})
                    (sut/apply-action [:pane/focus 0] {})
                    (sut/apply-action [:title/saved] {:value {:id "b" :title "New B" :label "New B"}}))]
      (should= "New B" (get-in state [:panes 1 :session-label]))
      (should= "A" (get-in state [:sessions 0 :label]))))
  (it "creates a new session only in the focused pane"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:session/open "a"] {})
                    (sut/apply-action [:layout/set 2] {})
                    (sut/apply-action [:session/created] {:value {:id "c" :crew "atticus" :label "C"}}))]
      (should= ["a" "c"] (mapv :current (:panes state)))
      (should= "c" (:current state)))))

(describe "drawer width"
  (it "keeps a dragged width between 200 and 480 pixels, and resets"
    (should= 300 (:sidebar-width (sut/apply-action sut/initial-state [:sidebar/width 300.4] {})))
    (should= 200 (:sidebar-width (sut/apply-action sut/initial-state [:sidebar/width 90] {})))
    (should= 480 (:sidebar-width (sut/apply-action sut/initial-state [:sidebar/width 900] {})))
    (should= nil (:sidebar-width (-> sut/initial-state
                                     (sut/apply-action [:sidebar/width 300] {})
                                     (sut/apply-action [:sidebar/width-reset] {}))))))

(describe "appearance"
  (it "follows the system unless the reader picks light or dark"
    (should= nil (:theme sut/initial-state))
    (should= "dark" (:theme (sut/apply-action sut/initial-state [:settings/theme] {:value "dark"})))
    (should= nil (:theme (-> sut/initial-state
                             (sut/apply-action [:settings/theme] {:value "light"})
                             (sut/apply-action [:settings/theme] {:value "system"}))))
    (should= nil (:theme (sut/apply-action sut/initial-state [:settings/theme] {:value "purple"})))))

(describe "layout shapes"
  (it "names layouts by shape, at most four across and two rows"
    (should= [4 1] (sut/layout-shape "4"))
    (should= [2 2] (sut/layout-shape "2x2"))
    (should= [4 2] (sut/layout-shape 8))
    (should= nil (sut/layout-shape "5")))
  (it "puts eight sessions on screen and keeps the shape in the URL"
    (let [sessions (mapv #(hash-map :id (str "s" %) :label (str "S" %) :crew "cordelia") (range 9))
          state (-> (assoc sut/initial-state :sessions sessions :token "t")
                    (sut/apply-action [:session/open "s0"] {})
                    (sut/apply-action [:layout/set "8"] {}))]
      (should= 8 (count (:panes state)))
      (should= "8" (:layout state))
      (should-contain "&layout=8" (sut/page-url state))
      (let [square (sut/apply-action state [:layout/set "2x2"] {})]
        (should= 4 (count (:panes square)))
        (should-contain "&layout=2x2" (sut/page-url square))
        (should= "2x2" (:layout (sut/apply-action sut/initial-state [:route/changed (sut/page-url square)] {})))))))

(describe "sub-agents in panes"
  (it "updates a child chip and clears it only when the parent's next turn starts"
    (let [event (fn [s e] (sut/apply-action s [:stream/event] {:value (assoc e :session "beacon")}))
          opened (assoc sut/initial-state :current "beacon")
          running (event opened {:type "subagent" :subagent "scout" :label "Fetch tides" :status "running"})
          done (event running {:type "subagent" :subagent "scout" :label "Fetch tides" :status "done"})]
      (should= [{:id "scout" :label "Fetch tides" :status "running"}] (:subagents running))
      (should= [{:id "scout" :label "Fetch tides" :status "done"}] (:subagents done))
      (should= (:subagents done) (:subagents (event done {:type "turn-end"})))
      (should= [] (:subagents (event done {:type "turn-start"})))
      (should= [] (:subagents (sut/apply-action (assoc done :draft "Again") [:message/send] {})))))
  (it "keeps running children, and drops finished ones, when the parent's next turn starts"
    (let [state (assoc sut/initial-state :current "beacon" :draft "Again"
                       :subagents [{:id "scout" :label "Scout" :status "running"} {:id "pilot" :label "Pilot" :status "done"}])]
      (should= ["scout"] (mapv :id (:subagents (sut/apply-action state [:stream/event] {:value {:type "turn-start" :session "beacon"}}))))
      (should= ["scout"] (mapv :id (:subagents (sut/apply-action state [:message/send] {}))))))
  (it "keeps saying a session is blocked through a slash command, and until a turn gets through"
    (let [end #(sut/apply-action %1 [:stream/event] {:value (merge {:type "turn-end" :session "beacon"} %2)})
          blocked (end (assoc sut/initial-state :current "beacon" :busy? true) {:blocked "compaction-failed"})]
      (should= "compaction-failed" (:blocked blocked))
      (should= "compaction-failed" (:blocked (end (assoc blocked :command-turn? true) {})))
      (should= nil (:blocked (end blocked {})))
      (should= nil (:blocked (sut/apply-action blocked [:session/unblock "beacon"] {})))
      (should= "compaction-failed" (:blocked (sut/apply-action (dissoc blocked :blocked) [:session/unblock-failed "beacon" "compaction-failed"] {})))))
  (it "takes the whole active list from the stream without touching the open conversation"
    (let [waiting [{:id "harbor" :label "Harbor" :state "your-turn"}]
          alone (assoc sut/initial-state :current "beacon" :messages [{:role :user :text "Lit?"}])]
      (doseq [state [alone (sut/apply-action alone [:layout/set "2"] {})]]
        (should= (assoc state :active waiting)
                 (sut/apply-action state [:stream/event] {:value {:type "active" :active waiting}})))))
  (it "knows which sessions on screen still wait, and stops them waiting once looked at"
    (let [state (assoc sut/initial-state :current "beacon"
                       :active [{:id "harbor" :state "your-turn"} {:id "beacon" :state "your-turn"} {:id "bilge" :state "working"}])
          split (assoc state :panes [{:current "beacon"} {:current "harbor"} {:current "bilge"} {:current nil}])]
      (should= ["beacon"] (sut/looked-at state))
      (should= ["beacon" "harbor"] (sut/looked-at split))
      (should= ["harbor" "bilge"] (map :id (:active (sut/apply-action state [:session/seen "beacon"] {}))))
      (should= 3 (count (:active (sut/apply-action state [:session/seen "bilge"] {}))))))
  (it "leaves what the reader has queued alone when a turn starts that nobody prompted"
    (let [state (assoc sut/initial-state :current "beacon" :queued [{:text "And the harbor?"}])
          start #(sut/apply-action state [:stream/event] {:value (merge {:type "turn-start" :session "beacon"} %)})]
      (should= [{:text "And the harbor?"}] (:queued (start {:unprompted true})))
      (should= true (:busy? (start {:unprompted true})))
      (should= [] (:queued (start {})))))
  (it "takes the server's word for what is running when the crews load"
    (let [loaded (sut/apply-action sut/initial-state [:crews/loaded] {:value {:crews ["cordelia"] :active [{:id "scout"}]}})]
      (should= [{:id "scout"}] (:active loaded))
      (should= [] (:active (sut/apply-action loaded [:crews/loaded] {:value {:crews ["cordelia"]}})))))
  (it "opens a child beside its parent, using an empty pane before expanding"
    (let [parent (assoc sut/initial-state :current "beacon" :session-label "Beacon"
                        :subagents [{:id "scout" :label "Fetch tides" :status "running"}])
          opened (sut/apply-action parent [:subagent/open "scout"] {})
          again (sut/apply-action (sut/apply-action opened [:pane/focus 0] {}) [:subagent/open "scout"] {})]
      (should= "2" (:layout opened))
      (should= ["beacon" "scout"] (mapv :current (:panes opened)))
      (should= "Fetch tides" (:session-label opened))
      (should= ["beacon" "scout"] (mapv :current (:panes again)))
      (should= 1 (:focused again))
      (let [empty-slot (-> opened (sut/apply-action [:layout/set "3"] {})
                           (sut/apply-action [:pane/close 1] {})
                           (sut/apply-action [:pane/focus 0] {}))]
        (should= "3" (:layout (sut/apply-action empty-slot [:subagent/open "scout"] {})))))))

(describe "child placement in a full grid"
  (it "keeps the parent and replaces the least recently focused other pane"
    (let [sessions (mapv #(hash-map :id (str "p" %) :label (str "P" %) :crew "cordelia") (range 8))
          state (-> (assoc sut/initial-state :sessions sessions)
                    (sut/apply-action [:session/open "p0"] {})
                    (sut/apply-action [:layout/set "8"] {})
                    (sut/apply-action [:pane/focus 3] {})
                    (sut/apply-action [:pane/focus 0] {})
                    (sut/apply-action [:stream/event] {:value {:type "subagent" :session "p0"
                                                               :subagent "scout" :label "Scout" :status "running"}}))
          opened (sut/apply-action state [:subagent/open "scout"] {})]
      (should= "8" (:layout opened))
      (should= 8 (count (:panes opened)))
      (should= "p0" (get-in opened [:panes 0 :current]))
      (should= "scout" (get-in opened [:panes 1 :current]))
      (should= "Scout" (:session-label opened))))
  (it "uses the next empty pane without changing a 2x2 layout"
    (let [state (-> (assoc sut/initial-state :current "beacon" :subagents [{:id "scout" :label "Scout"}])
                    (sut/apply-action [:layout/set "2x2"] {})
                    (sut/apply-action [:pane/focus 0] {}))
          opened (sut/apply-action state [:subagent/open "scout"] {})]
      (should= "2x2" (:layout opened))
      (should= "beacon" (get-in opened [:panes 0 :current]))
      (should= "scout" (get-in opened [:panes 1 :current])))))

(describe "child placement with rows"
  (it "adds a column from a full 2x2 without losing the parent's neighbors"
    (let [sessions (mapv #(hash-map :id (str "p" %)) (range 8))
          state (-> (assoc sut/initial-state :sessions sessions)
                    (sut/apply-action [:session/open "p0"] {})
                    (sut/apply-action [:layout/set "2x2"] {})
                    (sut/apply-action [:pane/focus 0] {})
                    (sut/apply-action [:stream/event] {:value {:type "subagent" :session "p0"
                                                               :subagent "scout" :label "Scout" :status "running"}}))
          opened (sut/apply-action state [:subagent/open "scout"] {})]
      (should= "6" (:layout opened))
      (should= ["p0" "p1" "p2" "p3" "scout" nil] (mapv :current (:panes opened))))))

(describe "child placement from another focused pane"
  (it "opens beside the originating pane, preserving the current focused conversation"
    (let [state (-> (assoc sut/initial-state :sessions [{:id "beacon"} {:id "harbor"}])
                    (sut/apply-action [:session/open "beacon"] {})
                    (sut/apply-action [:layout/set "2"] {})
                    (sut/apply-action [:pane/focus 0] {})
                    (sut/apply-action [:stream/event] {:value {:type "subagent" :session "beacon"
                                                               :subagent "scout" :label "Scout" :status "running"}})
                    (sut/apply-action [:pane/focus 1] {}))
          opened (sut/apply-action state [:subagent/open "scout" "beacon"] {})]
      (should= ["beacon" "harbor" "scout"] (mapv :current (:panes opened)))
      (should= 2 (:focused opened)))))

(describe "child placement between panes"
  (it "keeps the parent even when opening from a different focused pane in a full grid"
    (let [sessions (mapv #(hash-map :id (str "p" %)) (range 8))
          state (-> (assoc sut/initial-state :sessions sessions)
                    (sut/apply-action [:session/open "p0"] {})
                    (sut/apply-action [:layout/set "8"] {})
                    (sut/apply-action [:pane/focus 0] {})
                    (sut/apply-action [:stream/event] {:value {:type "subagent" :session "p0"
                                                               :subagent "scout" :label "Scout" :status "running"}})
                    (sut/apply-action [:pane/focus 1] {}))
          opened (sut/apply-action state [:subagent/open "scout" "p0"] {})]
      (should= "p0" (get-in opened [:panes 0 :current]))
      (should= "p1" (get-in opened [:panes 1 :current]))
      (should= "scout" (get-in opened [:panes 2 :current])))))

(describe "sign-in methods and person"
  (it "records the methods and signed-in person"
    (let [state (-> sut/initial-state
                    (sut/apply-action [:sign-in/methods] {:value [{:type "oidc"}]})
                    (sut/apply-action [:me/loaded] {:value {:name "Ada"}}))]
      (should= [{:type "oidc"}] (:sign-in-methods state))
      (should= {:name "Ada"} (:me state)))))

(describe "files in the composer"
  (it "waits for upload and sends an attachment without text"
    (let [uploading (sut/apply-action (assoc sut/initial-state :current "beacon") [:attachment/add]
                                     {:value {:local-id "a" :name "lamp.png" :media-type "image/png" :progress 0}})
          waiting (sut/apply-action uploading [:message/send] {})
          ready (sut/apply-action uploading [:attachment/uploaded "a"]
                                  {:value {:id "f3" :name "lamp.png" :media-type "image/png"}})
          sent (sut/apply-action ready [:message/send] {})]
      (should= uploading waiting)
      (should= "f3" (get-in ready [:attachments 0 :id]))
      (should= [] (:attachments sent))
      (should= "f3" (get-in sent [:messages 0 :attachments 0 :id]))))
  (it "removes a file from the composer"
    (let [state (assoc sut/initial-state :attachments [{:local-id "a"} {:local-id "b"}])]
      (should= [{:local-id "b"}] (:attachments (sut/apply-action state [:attachment/remove "a"] {}))))))

(defn- press [state & actions]
  (reduce #(sut/apply-action %1 %2 {}) state actions))

(defn- running-panes
  "Three panes, p0 focused, with turns running in p0 and p1."
  []
  (reduce (fn [state id] (sut/apply-action state [:stream/event] {:value {:type "turn-start" :session id}}))
          (press (assoc sut/initial-state :token "t" :current "p0")
                 [:layout/set "3"] [:pane/focus 1] [:session/open "p1"] [:pane/focus 2] [:session/open "p2"] [:pane/focus 0])
          ["p0" "p1"]))

(describe "stopping the running turn"
  (it "asks on the first Escape and stops on the second"
    (let [asked (press (working) [:escape/press])]
      (should= :asked (:stopping asked))
      (should= #{} (sut/stops-sent asked))
      (should= :sent (:stopping (press asked [:escape/press])))
      (should= #{"beacon"} (sut/stops-sent (press asked [:escape/press])))))
  (it "does nothing on Escape with no turn running"
    (let [idle (assoc sut/initial-state :token "t" :current "beacon")]
      (should= idle (press idle [:escape/press]))))
  (it "does nothing on Escape while a slash command runs, which shows no working line"
    (let [state (press (assoc sut/initial-state :token "t" :current "beacon" :draft "/status") [:message/send])]
      (should= state (press state [:escape/press]))))
  (it "does nothing more on Escape once the stop is sent"
    (let [stopping (press (working) [:turn/stop])]
      (should= stopping (press stopping [:escape/press]))))
  (it "takes the question back, but not a stop already sent"
    (should= nil (:stopping (press (working) [:escape/press] [:stop/withdraw])))
    (should= :sent (:stopping (press (working) [:turn/stop] [:stop/withdraw]))))
  (it "keeps the question while the turn streams and the clock ticks"
    (let [state (-> (press (working) [:escape/press]) (turn "turn-start")
                    (sut/apply-action [:stream/event] {:value {:type "chatter" :session "beacon" :text "Lit"}})
                    (sut/apply-action [:time/tick] {:value 1000}))]
      (should= :asked (:stopping state))))
  (it "is over when the turn ends, so the next turn starts clean"
    (let [state (-> (queued) (press [:turn/stop]) (turn "turn-end") (turn "turn-start"))]
      (should= true (:busy? state))
      (should= nil (:stopping state))))
  (it "goes back to working when the server stopped nothing"
    (should= nil (:stopping (press (working) [:turn/stop] [:stop/failed "beacon"]))))
  (it "goes back to working when a reload finds a turn still running"
    (let [state (sut/apply-action (press (working) [:turn/stop]) [:session/pane-loaded "beacon"]
                                  {:value {:id "beacon" :crew "cordelia" :busy true :messages []}})]
      (should= true (:busy? state))
      (should= nil (:stopping state))))
  (it "closes each open panel before it asks"
    (doseq [open [{:settings-open? true} {:user-menu-open? true} {:search-open? true} {:layout-menu? true}
                  {:title-editing? true} {:draft "/st" :command-menu-closed? false :commands {"beacon" [{:name "status"}]}}]]
      (let [closed (press (merge (working) open) [:escape/press])]
        (should= nil (:stopping closed))
        (should= :asked (:stopping (press closed [:escape/press]))))))
  (it "asks only about the focused pane"
    (let [state (press (running-panes) [:escape/press])]
      (should= [:asked nil nil] (mapv :stopping (:panes state)))))
  (it "stops the pane whose button was pressed, focused or not"
    (let [state (press (running-panes) [:turn/stop "p1"])]
      (should= [nil :sent nil] (mapv :stopping (:panes state)))
      (should= #{"p1"} (sut/stops-sent state))
      (should= "p0" (:current state))
      (should= [nil nil nil] (mapv :stopping (:panes (press state [:stop/failed "p1"]))))))
  (it "takes the question back when another pane gets the focus"
    (let [state (press (running-panes) [:escape/press] [:pane/focus 1] [:stop/withdraw])]
      (should= [nil nil nil] (mapv :stopping (:panes state))))))

(describe "tools a stopped turn left unfinished"
  (it "stop spinning when the turn ends"
    (let [state (-> (working) (turn "turn-start")
                    (sut/apply-action [:stream/event] {:value {:type "tool-call" :session "beacon" :id "a" :tool "exec__run"}}))]
      (should= nil (:status (last (:messages state))))
      (should= "unfinished" (:status (last (:messages (turn state "turn-end")))))))
  (it "do not spin when the conversation is opened again"
    (let [loaded #(:status (first (:messages (sut/apply-action (assoc sut/initial-state :current "beacon") [:session/loaded]
                                                               {:value {:busy % :messages [{:role "tool" :id "a" :tool "exec__run"}]}}))))]
      (should= "unfinished" (loaded false))
      (should= nil (loaded true)))))

(defn- streamed
  "The conversation after these events arrive in a working session, as [role text] pairs."
  [& events]
  (let [state (reduce (fn [state event] (sut/apply-action state [:stream/event] {:value (assoc event :session "beacon")}))
                      (assoc sut/initial-state :current "beacon" :busy? true) events)]
    (mapv (juxt (comp keyword :role) :text) (:messages state))))

(describe "what a crew says mid-turn"
  (it "stays its own message when more words follow it"
    (should= [[:assistant "The bilge is dry."] [:assistant "All secure."]]
             (streamed {:type "chatter" :text "The bilge is dry."} {:type "aside" :text "The bilge is dry."}
                       {:type "chatter" :text "All "} {:type "chatter" :text "secure."}
                       {:type "reply" :text "All secure."})))
  (it "is kept apart from words written just before it"
    (should= [[:assistant "Let me look. "] [:assistant "Dry."]]
             (streamed {:type "chatter" :text "Let me look. "} {:type "chatter" :text "Dry."} {:type "aside" :text "Dry."})))
  (it "leaves later words alone when the notice arrives late"
    (should= [[:assistant "All secure."]]
             (streamed {:type "chatter" :text "All "} {:type "aside" :text "Dry."} {:type "reply" :text "All secure."}))))

(describe "thinking as it streams"
  (it "grows one piece, and starts another after a tool"
    (should= [[:thinking "Start with the lens."] [:tool "exec__run"] [:thinking "Now the hatch."] [:assistant "Done."]]
             (streamed {:type "thinking" :text "Start with "} {:type "thinking" :text "the lens."}
                       {:type "tool-call" :id "1" :tool "exec__run"}
                       {:type "thinking" :text "Now the hatch."}
                       {:type "chatter" :text "Done."} {:type "reply" :text "Done."})))
  (it "opens the folded line of a failed tool that thinking came before"
    (let [state (reduce (fn [state event] (sut/apply-action state [:stream/event] {:value (assoc event :session "beacon")}))
                        (assoc sut/initial-state :current "beacon" :busy? true)
                        [{:type "thinking" :text "Hm."} {:type "tool-call" :id "1" :tool "exec__run"}
                         {:type "tool-result" :id "1" :status "error" :result "no"}])]
      (should-contain (:id (first (:messages state))) (:open-runs state)))))

(describe "an update to Lido"
  (it "is offered until put off, and offered again only for a newer one"
    (let [hear  (fn [state version] (sut/apply-action state [:stream/event] {:value {:type "version" :version version}}))
          ready (-> sut/initial-state (hear "spring") (hear "summer"))
          later (sut/apply-action ready [:update/later] {})]
      (should= true (:update-ready? ready))
      (should= nil (:update-ready? later))
      (should= nil (:update-ready? (hear later "summer")))
      (should= true (:update-ready? (hear later "autumn")))
      (should= nil (:update-ready? (hear ready "spring")))))
  (it "gives back drafts and uploaded files only to the session they were written in"
    (let [lantern {:local-id "a" :id "abc123abc123" :name "lantern.png" :media-type "image/png"}
          saved   (sut/drafts (assoc sut/initial-state :current "beacon" :draft "And the tide?"
                                     :attachments [(assoc lantern :preview "blob:1") {:local-id "b" :name "watch.pdf" :progress 65}]))
          restore (fn [session] (sut/apply-action (assoc sut/initial-state :current session) [:drafts/restore] {:value saved}))]
      (should= ["And the tide?" [lantern]] ((juxt :draft :attachments) (restore "beacon")))
      (should= ["" []] ((juxt :draft :attachments) (restore "harbor"))))))
