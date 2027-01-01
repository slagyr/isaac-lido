(ns lido.proto.pages
  "The component pages: each part of the page in all its states. A page has
   sections; a section is one state, rendered by the real view (:view) from
   a mock page state (:state). Clicks apply the real actions to that
   section's own state. Add a section whenever a component gains a state,
   mark it :new? until it has been reviewed (the What's new page collects those),
   and keep old ones: the pages are the record of how each part looks."
  (:require [lido.proto.fixtures :as f]))

(def tool-pair [f/read-call f/grep-call])


(def ts-now (.getTime (js/Date. "2026-12-07T21:30:00Z")))
(defn- at [minutes-ago] (.toISOString (js/Date. (- ts-now (* minutes-ago 60000)))))
(defn- ts-state [messages & [overrides]]
  (f/open messages (merge {:now ts-now :time-zone "America/Denver"} overrides)))
(def today-messages
  [(assoc f/question :at (at 92)) (assoc f/ack :at (at 92))
   {:role :assistant :text "Checking the beacon log first." :at (at 91)}
   (assoc f/read-call :at (at 91)) (assoc f/grep-call :at (at 91))
   {:role :assistant :text f/short-reply :model "sprint" :reason "quick lookup" :tokens 18342 :at (at 90)}
   {:role :user :text "And the north pier lantern?" :at (at 88)}
   {:role :assistant :text "Lit, but its fuel is at 20%. I'd refill it before dusk." :model "sprint" :tokens 4210 :at (at 87)}
   {:role :user :text "Refill it, then log the fuel." :at (at 41)}
   {:role :assistant :text "Done: north lantern refilled, fuel logged at 100%." :model "sprint" :tokens 26877 :at (at 40)}])
(def across-days
  [{:role :user :text "Is the fog horn working?" :at (at (+ 1440 230))}
   {:role :assistant :text "Yes. Tested at 4:05, all three blasts clear." :model "sprint" :at (at (+ 1440 229))}
   {:role :user :text "Morning! Any trouble overnight?" :at (at 400)}
   {:role :assistant :text "Quiet night. The beacon stayed lit and the ferry docked on time." :model "sprint" :at (at 399)}])
(def older
  [{:role :user :text "Start the spring seed order." :at (at (* 1440 9))}
   {:role :assistant :text "Started: 12 varieties, ready for your review." :model "scholar" :tokens 1204511 :at (at (- (* 1440 9) 13))}
   {:role :user :text "Approve the seed order." :at (at (+ (* 1440 3) 300))}
   {:role :assistant :text "Approved and sent." :model "sprint" :at (at (+ (* 1440 3) 299))}
   {:role :user :text "Did the seeds arrive?" :at (at 15)}
   {:role :assistant :text "Yes, this morning. All 12 packets." :model "sprint" :at (at 14)}])
(def in-progress
  [{:role :user :text "Check the south pier too." :at (at 1)}
   (assoc f/ack :text "Heading to the south pier logs now." :at (at 1))
   (assoc f/read-call :at (at 0)) (assoc f/running-call :at (at 0))])

(def pages
  [{:id "messages" :group "Conversation" :label "Messages"
    :lede "The turns in a conversation: the reader's message, the crew's reply, the ack while the crew works, quiet notes and errors."
    :view :transcript
    :sections
    [{:title "The reader's message" :meta "No fill, a thin accent outline and softer text: it reads apart from the crew's filled bubbles without glaring."
      :state (f/open [f/question])}
     {:title "A photo in the conversation"
      :state (f/open [{:role :user :text "Look at the lantern" :attachments
                       [{:id "abc123abc123" :name "lantern.png" :media-type "image/png"}]}])}
     {:title "A short reply" :state (f/open [f/question {:role :assistant :text f/short-reply}])}
     {:title "A turn's final reply"
      :meta "Ends with when it was written and the model that wrote it."
      :state (f/open [f/question {:role :assistant :text f/short-reply :model "sprint" :reason "quick lookup"}])}
     {:title "The ack" :meta "Shown while the crew works, and saved with the session."
      :state (f/open [f/question f/ack])}
     {:title "A reply still streaming" :state (f/open [f/question {:role :assistant :text "The beacon reported lit all" :pending? true}])}
     {:title "A note" :state (f/open [f/question {:role :note :text "Tidying up my notes…"}])}
     {:title "An error" :state (f/open [f/question {:role :error :text "The model didn't answer: quota exceeded."}])}]}

   {:id "slash-commands" :group "Conversation" :label "Slash commands"
    :lede "Command suggestions and one-shot command answers, separate from the crew's replies."
    :view :page
    :sections
    (let [commands [{:name "crew" :description "Show or switch crew"}
                    {:name "harden" :description "Entry point for /harden and manual harden runs. The procedure lives in the hardening skill: load that skill and follow it. Use when checking product quality bars, or as a discoverable entry for the crew."}
                    {:name "model" :description "Show or switch model"}
                    {:name "review" :description "Review a file against the crew's checklist" :params ["file"]}
                    {:name "status" :description "Show session status"}]
          state (fn [draft messages] (f/open messages {:draft draft :commands {"lido-beacon" commands}}))]
      [{:title "All commands" :state (state "/" [])}
       {:title "Filtered" :state (state "/m" [])}
       {:title "One match" :state (state "/st" [])}
       {:title "A long description and a parameter" :meta "Descriptions stop at two lines; hover a row for the whole text. Parameters follow the name."
        :state (state "/h" [])}
       {:title "No matches" :state (state "/xyz" [])}
       {:title "/status" :state (state "" [{:role :user :text "/status"}
                                             {:role :command :command "status" :text "Crew: cordelia\nModel: echo"}])}
       {:title "/model with an argument" :state (state "" [{:role :user :text "/model echo"}
                                                               {:role :command :command "model" :text "Model: echo"}])}
       {:title "Unknown command" :state (state "" [{:role :user :text "/unknown"}
                                                      {:role :command :command "unknown" :text "unknown command: /unknown"}])}])}

   {:id "tool-calls" :group "Conversation" :label "Tool calls"
    :lede "Consecutive tool calls fold into one line. Open the run to see its cards, then open a card to read and copy its result."
    :view :transcript
    :sections
    [{:title "A background command reports back" :meta "one folded line, like a tool call. Click it to see the output."
      :state (f/open f/ping-conversation)}
     {:title "The same report, opened" :meta "long output scrolls in its own box."
      :state (f/open f/ping-conversation {:open-runs #{"r1"}})}
     {:title "A background command that failed, and one still going"
      :state (f/open [(assoc f/ping-report :id "r2" :command "bb features" :status "error" :result "exit 1")
                      {:role :report :id "r3" :command "tail -f logs/beacon.log" :result "Beacon lit."}])}
     {:title "One call, collapsed" :state (f/open [f/read-call])}
     {:title "A run of four, collapsed" :state (f/open f/tools)}
     {:title "The run opened" :meta "Click the folded line."
      :state (f/open f/tools {:open-runs #{"t1"}})}
     {:title "One call opened: a file read" :meta "Reads and greps are highlighted as code."
      :state (f/open [(assoc f/read-call :open? true) f/grep-call] {:open-runs #{"t1"}})}
     {:title "One call opened: an edit" :meta "Edits show their diff."
      :state (f/open [(assoc f/edit-call :id "t1" :open? true)] {:open-runs #{"t1"}})}
     {:title "A call cut off when the turn was stopped" :state (f/open [f/read-call (assoc f/running-call :status "unfinished")] {:open-runs #{(:id f/read-call)}})}
     {:title "A call still running" :state (f/open [f/read-call f/running-call])}
     {:title "A failed call" :meta "A failure opens its run and its result."
      :state (f/open [f/read-call (assoc f/failed-call :open? true)] {:open-runs #{"t1"}})}
     {:title "A long result" :meta "Results scroll past 16rem."
      :state (f/open [(assoc f/grep-call :id "t1" :open? true :result f/long-result)] {:open-runs #{"t1"}})}]}

   {:id "replies" :group "Conversation" :label "Replies"
    :lede "Replies render Markdown, including scrollable tables and highlighted code (Clojure, Gherkin and more)."
    :view :transcript
    :sections
    [{:title "Code" :state (f/open [{:role :assistant :text f/reply}])}
     {:title "Steps with code"
      :state (f/open [{:role :assistant :text "1. Check the north lantern:\n   ```sh\n   bb lantern --pier north\n   ```\n2. Log the fuel\n\n   Note the remaining supply.\n3. Test the wick"}])}
     {:title "Copy button" :meta "Hover or focus the code to reveal the copy button."
      :state (f/open [{:role :assistant :text f/reply}])}
     {:title "Gherkin and a list" :state (f/open [{:role :assistant :text f/gherkin-reply}])}
     {:title "Headings, links and quotes"
      :state (f/open [{:role :assistant :text "## Tonight\n\nThe [tide tables](https://example.com/tides) say high water at 21:40.\n\n> Keep the north lantern lit until the ferry docks.\n\n1. Refill the north lantern\n2. Log the fuel\n3. Check the fog horn"}])}
     {:title "Files and inline code"
      :state (f/open [{:role :assistant :text "Files checked:\n\n| File | Lines |\n| --- | ---: |\n| `src/marigold/beacon.clj` | 42 |\n| `src/marigold/tender.clj` | 7 |"}])}
     {:title "Column alignment and inline formatting"
      :state (f/open [{:role :assistant :text "Name | Status | Count\n:--- | :---: | ---:\n**North beacon** | *lit* | 42\n[South pier](https://example.com/pier) | `pending` | 7"}])}
     {:title "Wide table on a phone"
      :meta "The table scrolls inside the reply; the conversation stays phone-width."
      :state (f/open [{:role :assistant :text "| File | Owner | Last updated | Status | Description |\n| --- | --- | --- | --- | --- |\n| `src/marigold/beacon.clj` | cordelia | 2026-12-08 | ready | Beacon switch and fuel state |\n| `src/marigold/tender.clj` | atticus | 2026-12-07 | pending | Dusk alert and lantern schedule |"}])}]}

   {:id "working" :group "Conversation" :label "Working"
    :lede "The line under the conversation while the crew works: \"<Crew> is working\" and how long the turn has run, counting up each second. The crew's ack shows once, in the conversation, not on this line. Stop, or Escape twice, ends the turn."
    :view :thinking
    :sections
    [{:title "Just sent" :state (f/open [f/question] {:busy? true :now ts-now :turn-started-at (- ts-now 3000)})}
     {:title "With the ack" :state (f/open [f/question] {:busy? true :ack (:text f/ack) :now ts-now :turn-started-at (- ts-now 9000)})}
     {:title "A long turn"
      :state (f/open [f/question f/ack f/read-call f/running-call] {:busy? true :ack (:text f/ack) :now ts-now :turn-started-at (- ts-now 74000)})}
     {:title "After the first Escape" :meta "any other key, or a click, takes the question back."
      :state (f/open [f/question] {:busy? true :stopping :asked :now ts-now :turn-started-at (- ts-now 9000)})}
     {:title "Stopping" :meta "from the second Escape, or Stop, until the turn ends."
      :state (f/open [f/question] {:busy? true :stopping :sent :now ts-now :turn-started-at (- ts-now 11000)})}
     {:title "Over an hour"
      :state (f/open [f/question f/read-call f/running-call] {:busy? true :now ts-now :turn-started-at (- ts-now 3790000)})}]}

   {:id "composer" :group "Page" :label "Composer"
    :lede "Writing to the crew selected in the sidebar. While the crew works, a sent prompt waits above the composer until the turn ends. Ctrl-Enter, or the arrow on the first one waiting, sends everything waiting into the running turn."
    :view :composer
    :sections
    [{:new? true :title "A blocked session" :meta "the conversation got too long and couldn't be shortened."
      :state (f/open [] {:blocked "compaction-failed"})}
     {:title "A new session" :state (f/state {})}
     {:title "Messages waiting while the crew works"
      :state (f/open [f/question] {:busy? true :queued [{:text "Also check whether the 04:00 sweep ran"}
                                                         {:text "And tell me when the beacon bean lands"}]})}
     {:title "Two attached files" :state (f/open [] {:attachments
       [{:local-id "a" :id "abc123abc123" :name "lantern.png" :media-type "image/png"
         :preview "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='48' height='48'%3E%3Crect width='48' height='48' fill='%23dbad42'/%3E%3C/svg%3E"}
        {:local-id "b" :name "watch.pdf" :media-type "application/pdf" :progress 65}]})}
     {:title "An open session" :state (f/open [])}
     {:title "A draft of several lines" :state (f/open [] {:draft "Refill the north lantern.\nThen log the fuel."})}
     {:title "While the crew works" :state (f/open [] {:draft "And the south pier?" :busy? true})}
     {:title "A command in the background, beside a sub-agent"
      :meta "the turn is over and you can write; the command reports back by itself."
      :state (f/open [] {:active [f/beacon] :subagents [{:id "sub-tides" :label "Fetch the tide tables" :status "running" :started (f/ago 1.1)}]})}
     {:title "A dozen things in the background, folded" :meta "more than three fold into one line. Click it to see them."
      :state (f/open [] {:active [f/crowded] :subagents f/many-subagents})}
     {:title "The same dozen, opened"
      :state (f/open [] {:active [f/crowded] :subagents f/many-subagents :open-runs #{"helpers"}})}
     {:title "Sub-agents at work"
      :meta "each sub-agent the session spawns shows as a little bot under the composer, spinning while it works. Clicking one opens its session."
      :state (f/open [] {:busy? true
                         :subagents [{:id "sub-tides" :label "Fetch the tide tables" :status "running"}
                                     {:id "sub-fuel" :label "Read the fuel log" :status "running"}]})}
     {:title "Sub-agents, some finished"
      :meta "a finished one keeps its bot, dimmed, with a ✓ (or ✗ if it failed), until the next turn starts."
      :state (f/open [] {:busy? true
                         :subagents [{:id "sub-tides" :label "Fetch the tide tables" :status "done"}
                                     {:id "sub-fuel" :label "Read the fuel log" :status "running"}
                                     {:id "sub-gulls" :label "Count the gulls on the north pier and log them" :status "failed"}]})}]}

   {:id "sidebar" :group "Page" :label "Sidebar"
    :lede "Crews by latest activity; expand one to see sessions from every comm."
    :view :sessions
    :sections
    [{:title "A crew open, with more sessions" :state (f/state {:open-crew "cordelia" :current "lido-beacon"})}
     {:title "The open session working" :state (f/state {:open-crew "cordelia" :current "lido-beacon" :busy? true})}
     {:title "Loading sessions" :state (f/state {:open-crew "cordelia" :crew-sessions {"cordelia" {:loading? true}}})}
     {:title "Show more loaded" :state (f/state {:open-crew "cordelia" :crew-sessions (assoc-in (:crew-sessions f/base) ["cordelia" :more] false)})}
     {:title "A crew with one session" :state (f/state {:open-crew "atticus"})}
     {:title "A crew with none" :state (f/state {:open-crew "bramble"})}
     {:title "All closed" :state (f/state {})}
     {:title "What each crew and session is doing, crew open"
      :meta "dot: your turn. Spinner: working. Clock: a command or sub-agent still runs in the background. Red: it failed, your turn."
      :state (f/state {:open-crew "cordelia" :current "lido-beacon" :active f/active})}
     {:title "The same, every crew closed" :meta "a crew shows one icon for each thing its sessions are doing."
      :state (f/state {:active f/active})}
     {:title "A session that failed" :state (f/state {:open-crew "atticus" :active f/active})}
     {:title "A session working" :meta "a busy or waiting session is always listed, even when it is not among the crew's newest."
      :state (f/state {:open-crew "bramble" :active f/active})}]}

   {:id "top-bar" :group "Page" :label "Floating title and menu"
    :lede "The title and account controls float over the conversation."
    :view :page
    :sections
    [{:title "Floating title" :height 250 :state (f/open [f/question])}
     {:title "User menu open" :height 250 :state (f/open [f/question] {:user-menu-open? true})}
     {:title "Settings open" :height 560 :state (f/open [f/question] {:settings-open? true})}]}

   {:id "search" :group "Page" :label "Search"
    :lede "Search every session on the host."
    :view :page
    :sections
    [{:title "Empty" :state (f/state {:search-open? true :sessions []})}
     {:title "Typing" :state (f/state {:search-open? true :search "beacon" :sessions []})}
     {:title "Results" :state (f/state {:search-open? true :search "beacon"})}
     {:title "No results" :state (f/state {:search-open? true :search "mermaid" :sessions []})}]}

   {:id "home" :group "Page" :label "Home"
    :lede "The empty screen of a new session: a greeting, starters, and the composer to start one by typing."
    :view :home
    :sections
    [{:title "Morning" :state (f/state {:hour 9})}
     {:title "Evening" :state (f/state {:hour 20})}]}

   {:id "sign-in" :group "Page" :label "Sign in"
    :lede "Before a token is saved on this device."
    :view :sign-in
    :sections
    [{:title "Sign in" :state (f/state {:token nil})}
     {:title "A refused token" :state (f/state {:token nil :auth-message "That token was refused."})}]}

   {:id "timestamps" :group "Conversation" :label "Timestamps"
    :lede "No dividers, labels or hover popups. A turn's final reply ends with a small line: its time, the model that wrote it, how long the turn took (from the reader's message) and the tokens it used. Today shows the time alone; earlier days add Yesterday, the weekday within a week, or the date. Times show in the reader's time zone. Replies written mid-turn, tool runs, acks and notes get no line."
    :view :transcript
    :sections
    [{:title "A conversation today" :meta "Only each turn's final reply gets a line; \"Checking the beacon log first.\" is written mid-turn, so it gets none."
      :state (ts-state today-messages)}
     {:title "Across two days" :state (ts-state across-days)}
     {:title "Older history" :meta "Within the last week the line names the weekday; older days show the date."
      :state (ts-state older)}
     {:title "A turn in progress" :state (ts-state in-progress {:busy? true})}]}])
