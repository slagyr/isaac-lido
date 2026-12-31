(ns isaac.lido.ui.views-spec
  (:require [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.views :as sut]
            [isaac.lido.ui.timestamps :as timestamps]
            [speclj.core #?(:clj :refer :cljs :refer-macros) [describe context it should should= should-contain should-not should-not-contain]]))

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

  (context "crew sidebar"
    (it "shows crew names and a way to start a session"
      (let [tree (sut/session-list {:crews ["cordelia" "atticus"]})]
        (should-contain "cordelia" (texts tree))
        (should-contain "atticus" (texts tree))
        (should= [[:session/new]] (get-in (find-first :button.new-session tree) [1 :on :click]))))

    (it "shows only the open crew's sessions with a show-more control"
      (let [tree (sut/session-list {:crews ["cordelia" "atticus"] :open-crew "cordelia"
                                    :crew-sessions {"cordelia" {:sessions [{:id "beacon" :label "Beacon"}] :more true}}})]
        (should-contain "Beacon" (texts tree))
        (should= "Show more" (last (find-first :button.show-more tree)))
        (should (find-first :span.crew-name tree)))))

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
      (should= "New session" (last (find-first :span.session-label (sut/page (assoc state :current nil) []))))))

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

  (it "ends a turn's final reply with its time and model, and leaves mid-turn replies bare"
    (let [tree (sut/transcript {:messages [{:role :user :text "First" :at "2026-12-07T19:58:00Z"}
                                          {:role :assistant :text "Checking." :at "2026-12-07T19:58:10Z"}
                                          {:role :assistant :text "Second" :model "sprint" :at "2026-12-07T20:08:00Z"}]
                                :time-zone "America/Denver" :now 1796679000000})
          metas (filter #(and (vector? %) (= :div.reply-meta (first %)))
                        (tree-seq #(or (vector? %) (seq? %)) seq tree))]
      (should= ["1:08 PM · sprint · 10m"] (map last metas))))

  (it "names the day before the time on earlier days, and the model alone without a time"
    (let [zone "America/Denver" at "2026-12-07T19:58:00Z"]
      (should= "12:58 PM" (timestamps/meta-time at 1796679000000 zone))
      (should= "Yesterday 12:58 PM" (timestamps/meta-time at 1796742000000 zone))
      (should= "Dec 7 12:58 PM" (timestamps/meta-time at 1797444000000 zone))
      (should= "sprint" (last (find-first :div.reply-meta (sut/transcript {:messages [{:role :assistant :text "Lit" :model "sprint"}]}))))))

  (it "adds the turn's length from the reader's message and the tokens it used"
    (let [tree (sut/transcript {:messages [{:role :user :text "First" :at "2026-12-07T19:58:00Z"}
                                          {:role :assistant :text "Second" :model "sprint" :tokens 18342 :at "2026-12-07T20:01:10Z"}]
                                :time-zone "America/Denver" :now 1796679000000})]
      (should= "1:01 PM · sprint · 3m 10s · 18k tokens" (last (find-first :div.reply-meta tree)))))

  (it "writes durations and token counts short"
    (should= ["0s" "42s" "3m" "3m 10s" "1h" "1h 4m"]
             (map timestamps/duration-text [400 42000 180000 190000 3600000 3840000]))
    (should= ["850 tokens" "1k tokens" "4.2k tokens" "18k tokens" "1.2M tokens"]
             (map timestamps/tokens-text [850 1000 4210 18342 1204511])))

  (it "says the crew is working and counts the turn's time"
    (let [tree (sut/page (assoc actions/initial-state :token "t" :current "beacon" :session-crew "cordelia"
                                :busy? true :now 1796679074000 :turn-started-at 1796679000000) [])]
      (should= "Cordelia is working" (last (find-first :span.status-crew tree)))
      (should= [" · " "1m 14s"] (rest (find-first :span.status-elapsed tree)))))

  (it "puts no line on a reply still streaming"
    (should-not (find-first :div.reply-meta (sut/transcript {:messages [{:role :assistant :text "Lit" :model "sprint" :pending? true}]}))))

  (it "names the weekday in a week and adds the year outside this year"
    (let [at "2026-12-07T19:58:00Z" zone "America/Denver"]
      (should= "Monday" (timestamps/day-text at 1797012000000 zone))
      (should= "Dec 7, 2026" (timestamps/day-text at 1830873600000 zone))))

  (it "puts no hover text on messages, which would cover what the reader is reading"
    (let [tree (sut/transcript {:messages [{:role :user :text "Ahoy" :at "2026-12-07T19:58:00Z"}
                                          {:role :assistant :text "Lit" :model "sprint" :reason "quick lookup"
                                           :at "2026-12-07T19:59:00Z"}]
                                :time-zone "America/Denver" :now 1796679000000})
          messages (filter #(and (vector? %) (= :div.message (first %)))
                           (tree-seq #(or (vector? %) (seq? %)) seq tree))]
      (should= 2 (count messages))
      (should= [nil nil] (map #(get-in % [1 :title]) messages))))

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

  (it "shows a code fence in the user's own words as a code block and nothing else formatted"
    (let [tree (sut/transcript {:messages [{:role :user :text "## plain\n```\n(plant :beets)\n```"}]})]
      (should= "(plant :beets)" (apply str (texts (find-first :pre tree))))
      (should= "Copy code" (get-in (find-first :button.copy-code tree) [1 :aria-label]))
      (should-not (find-first :h2 tree))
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

  (it "offers Send now once, for everything waiting, until the turn is stopping"
    (let [state   (assoc actions/initial-state :token "t" :current "beacon" :session-crew "cordelia" :busy? true
                         :queued [{:text "First"} {:text "Second"}])
          nodes   (fn [state tag] (->> (tree-seq #(or (vector? %) (seq? %)) seq (sut/page state []))
                                       (filter #(and (vector? %) (= tag (first %))))))
          buttons (nodes state :button.send-now)]
      (should= 2 (count (nodes state :span.queued-label)))
      (should= [[[:queue/join "beacon"]]] (mapv #(get-in % [1 :on :click]) buttons))
      (should= [] (vec (nodes (update state :queued (partial mapv #(assoc % :joining? true))) :button.send-now)))
      (should= [] (vec (nodes (assoc state :stopping :sent) :button.send-now)))
      (should= [] (vec (nodes (assoc state :busy? false) :button.send-now)))))

  (it "shows queued prompts above the composer and keeps send available while the crew works"
    (let [tree (sut/page (assoc actions/initial-state :token "t" :current "beacon" :busy? true :draft "More"
                                :queued [{:text "Also check the cron"}]) [])]
      (should-contain "Waiting for The crew to finish" (texts tree))
      (should-contain "Also check the cron" (texts tree))
      (should= false (get-in (find-first :button.phone-send tree) [1 :disabled]))))

  (it "names another person's message but not the reader's own"
    (let [tree (sut/page (assoc actions/initial-state :token "t" :current "beacon" :me {:id "phone"}
                                :messages [{:role "user" :text "Mine" :sender "phone" :sender-id "phone"}
                                           {:role "user" :text "Theirs" :sender "Ada Lovelace" :sender-id "ada"}]) [])
          labels (->> (tree-seq #(or (vector? %) (seq? %)) seq tree)
                      (filter #(and (vector? %) (= :span.message-sender (first %))))
                      (map second))]
      (should= ["Ada Lovelace"] labels)))

  (it "shows a sub-agent's result as its report, not as the reader's message"
    (let [tree (sut/page (assoc actions/initial-state :token "t" :current "beacon"
                                :messages [{:role "subagent" :text "Signed in; at **/admin**." :sender "Quiet Thyme"}]) [])]
      (should (find-first :div.message.subagent tree))
      (should-contain "Quiet Thyme reported" (texts tree))
      (should-not (find-first :span.message-sender tree))))

  (it "leaves the sidebar's marks and times as they are when every session is quiet"
    (let [tree (sut/session-list (assoc actions/initial-state :token "t" :crews ["cordelia"] :crew-updated {"cordelia" "2026-12-03T10:00:00Z"} :now 1796292190000))]
      (should= nil (find-first :span.crew-states tree))
      (should-contain "3m ago" (texts tree))))
  (it "folds the background work only past three, however it is made up"
    (let [command #(hash-map :id (str "e" %) :command (str "bb " %))
          state (fn [n] {:current "beacon" :active [{:id "beacon" :state "background" :commands (mapv command (range n))}]})]
      (should= nil (find-first :button.helpers-toggle (sut/subagents (state 3))))
      (should-contain "bb 2" (texts (sut/subagents (state 3))))
      (should-contain "4 commands running" (texts (sut/subagents (state 4))))
      (should= nil (find-first :span.command-label (sut/subagents (state 4))))
      (should-contain "bb 3" (texts (sut/subagents (assoc (state 4) :open-runs #{"helpers"}))))))
  (it "shows how long a running sub-agent under the composer has worked"
    (let [tree (sut/subagents {:current "beacon" :now 1796292190000
                               :subagents [{:id "scout" :label "Scout" :status "running" :started "2026-12-03T10:00:00Z"}]})]
      (should-contain "3m 10s" (texts tree))))

  (it "keeps a crew's sessions on screen while they refresh"
    (let [base (assoc actions/initial-state :token "t" :crews ["cordelia"] :open-crew "cordelia")
          refreshing (sut/page (assoc base :crew-sessions {"cordelia" {:sessions [{:id "beacon" :label "Beacon"}] :loading? true}}) [])
          first-load (sut/page (assoc base :crew-sessions {"cordelia" {:loading? true}}) [])]
      (should-contain "Beacon" (texts refreshing))
      (should-not-contain "Loading sessions…" (texts refreshing))
      (should-contain "Loading sessions…" (texts first-load))))

  (it "an empty pane's New session opens the new-session composer in that pane"
    (let [state (-> (actions/apply-action (assoc actions/initial-state :token "t" :crews ["cordelia"] :host-crew "cordelia")
                                          [:route/changed "/lido/sessions/beacon?panes=beacon,,harbor&layout=3"] {})
                    (actions/apply-action [:pane/focus 1] {})
                    (actions/apply-action [:session/new] {}))
          tree (sut/page state [])
          panes (->> (tree-seq #(or (vector? %) (seq? %)) seq tree)
                     (filter #(and (vector? %) (= :section.pane (first %)))))]
      (should= true (get-in state [:panes 1 :new-session?]))
      (should= nil (find-first :div.slot-picker (nth panes 1)))
      (should (find-first :form.composer (nth panes 1)))))

  (it "shows the page's flash note"
    (let [tree (sut/page (assoc actions/initial-state :token "t" :flash {:id 3 :text "Copied to clipboard"}) [])]
      (should= :div.flash (first (find-first :div.flash tree)))
      (should-contain "Copied to clipboard" (texts tree))))

  (it "shows a session loading instead of its start"
    (let [tree (sut/page (assoc actions/initial-state :token "t" :current "beacon" :session/loading? true) [])]
      (should-contain "Loading the conversation…" (texts tree))
      (should-not-contain "Start of the session" (texts tree))))

  (context "sign-in"
    (it "asks for a token without exposing the sessions or widgets"
      (let [tree (sut/page actions/initial-state [{:id :marigold/beacon :title "Beacon" :view [:p "Lit"]}])
            field (find-first :input tree)]
        (should= "password" (get-in field [1 :type]))
        (should-contain "Token" (texts tree))
        (should-contain "Sign in" (texts tree))
        (should-contain "Ask whoever runs this Isaac for a Lido token." (texts tree))
        (should-not (some #(re-find #"auth mint" (str %)) (texts tree)))
        (should-not (some #{"Beacon"} (texts tree)))))

    (it "offers Google without a token field when Google alone is configured"
      (let [tree (sut/page (assoc actions/initial-state :sign-in-methods
                                  [{:type "oidc" :id "google" :issuer "https://accounts.google.com"
                                    :client-id "example.apps.googleusercontent.com"}]) [])]
        (should= nil (find-first :input tree))
        (should-contain "Sign in with Google" (texts tree))))

    (it "shows the refusal message after a rejected token"
      (should-contain "That token was refused."
                      (texts (sut/page (assoc actions/initial-state :auth-message "That token was refused.") [])))))

  (context "page"

    (it "lays out sessions, the conversation and the widgets"
      (let [tree (sut/page (assoc actions/initial-state :token "phone-secret") [{:id :marigold/beacon :title "Beacon" :view [:p "Lit"]}])]
        (should= :div.lido (first tree))
        (should-contain "New session" (texts tree))
        (should-contain "Beacon" (texts tree))
        (should= "Account" (get-in (find-first :button.account-button tree) [1 :aria-label]))))))

(describe "command presentation"
  (it "renders a command menu for a slash draft and a result without a caret"
    (let [state (-> (assoc actions/initial-state :token "test" :current "beacon" :session-crew "cordelia")
                    (actions/apply-action [:commands/loaded] {:value {:commands [{:name "status" :description "Show session status"}]}})
                    (actions/apply-action [:draft/set] {:value "/st"})
                    (assoc :messages [{:role :command :command "status" :text "Crew: cordelia"}]))
          tree (sut/page state [])]
      (should-contain "command-name" (pr-str tree))
      (should-contain "Show session status" (pr-str tree))
      (should-contain "command-output" (pr-str tree))
      (should-not-contain "caret" (pr-str tree))))

  (it "shows a command's parameters after its name and its full description on hover"
    (let [long-text "Plan work with Gherkin features. Use when the user says /plan-with-features or asks to plan with acceptance tests, then follow the planning skill."
          state (-> (assoc actions/initial-state :token "test" :current "beacon" :session-crew "cordelia")
                    (actions/apply-action [:commands/loaded] {:value {:commands [{:name "review" :description long-text :params ["file" "focus"]}]}})
                    (actions/apply-action [:draft/set] {:value "/re"}))
          tree (sut/page state [])
          option (find-first :button.command-option tree)]
      (should-contain "<file> <focus>" (pr-str (find-first :span.command-params tree)))
      (should= long-text (get-in option [1 :title])))))

(describe "drawer width"
  (it "puts a resize handle on the sidebar and the chosen width on the page"
    (let [tree (sut/page (assoc actions/initial-state :token "t" :sidebar-width 320) [])]
      (should= [[:sidebar/resize-start]] (get-in (find-first :div.sidebar-resizer tree) [1 :on :pointerdown]))
      (should= [[:sidebar/width-reset]] (get-in (find-first :div.sidebar-resizer tree) [1 :on :dblclick]))
      (should= "320px" (get-in tree [1 :style :--sidebar-width])))))

(describe "split view dialogs"
  (it "opens settings and search once for the page, not in every pane"
    (let [sessions (mapv #(hash-map :id (str "s" %) :label (str "S" %) :crew "cordelia") (range 3))
          state (-> (assoc actions/initial-state :token "t" :sessions sessions)
                    (actions/apply-action [:session/open "s0"] {})
                    (actions/apply-action [:layout/set "3"] {})
                    (assoc :settings-open? true :search-open? true))
          count-of (fn [tag tree] (count (filter #(and (vector? %) (= tag (first %)))
                                                 (tree-seq #(or (vector? %) (seq? %)) seq tree))))
          tree (sut/page state [])]
      (should= 3 (count-of :section.pane tree))
      (should= 1 (count-of :section.settings-sheet tree)))))

(describe "attachment views"
  (it "shows two composer chips and a thumbnail in the conversation"
    (let [state {:draft "" :current "beacon" :token "secret"
                 :attachments [{:local-id "a" :name "lamp.png" :media-type "image/png" :progress 50}
                               {:local-id "b" :name "log.txt" :media-type "text/plain" :id "b"}]}
          composer (sut/composer state)
          transcript (sut/transcript (assoc state :messages [{:role :user :text "" :attachments [{:id "a" :name "lamp.png" :media-type "image/png"}]}]))]
      (should-contain "lamp.png" (pr-str composer))
      (should-contain "log.txt" (pr-str composer))
      (should-contain ":attachment/remove" (pr-str composer))
      (should-contain "/attachments/a-lamp.png" (pr-str transcript)))))
