(ns lido.proto.pages
  "The component pages: each part of the page in all its states. A page has
   sections; a section is one state, rendered by the real view (:view) from
   a mock page state (:state). Clicks apply the real actions to that
   section's own state. Add a section whenever a component gains a state,
   and keep old ones: the pages are the record of how each part looks."
  (:require [lido.proto.fixtures :as f]
            [lido.proto.proposals :as proposals]))

(def tool-pair [f/read-call f/grep-call])

(def pages
  [{:id "messages" :group "Conversation" :label "Messages"
    :lede "The turns in a conversation: the reader's message, the crew's reply, the ack while the crew works, quiet notes and errors."
    :view :transcript
    :sections
    [{:title "The reader's message" :state (f/open [f/question])}
     {:title "A short reply" :state (f/open [f/question {:role :assistant :text f/short-reply}])}
     {:title "A reply with the model that answered"
      :meta "Hover the reply: the title says which model answered and why."
      :state (f/open [f/question {:role :assistant :text f/short-reply :model "sprint" :reason "quick lookup"}])}
     {:title "The ack" :meta "Shown while the crew works, and saved with the session."
      :state (f/open [f/question f/ack])}
     {:title "A reply still streaming" :state (f/open [f/question {:role :assistant :text "The beacon reported lit all" :pending? true}])}
     {:title "A note" :state (f/open [f/question {:role :note :text "Tidying up my notes…"}])}
     {:title "An error" :state (f/open [f/question {:role :error :text "The model didn't answer: quota exceeded."}])}]}

   {:id "tool-calls" :group "Conversation" :label "Tool calls"
    :lede "Consecutive tool calls fold into one line. Open the run to see its cards, then open a card to read and copy its result."
    :view :transcript
    :sections
    [{:title "One call, collapsed" :state (f/open [f/read-call])}
     {:title "A run of four, collapsed" :state (f/open f/tools)}
     {:title "The run opened" :meta "Click the folded line."
      :state (f/open f/tools {:open-runs #{"t1"}})}
     {:title "One call opened: a file read" :meta "Reads and greps are highlighted as code."
      :state (f/open [(assoc f/read-call :open? true) f/grep-call] {:open-runs #{"t1"}})}
     {:title "One call opened: an edit" :meta "Edits show their diff."
      :state (f/open [(assoc f/edit-call :id "t1" :open? true)] {:open-runs #{"t1"}})}
     {:title "A call still running" :state (f/open [f/read-call f/running-call])}
     {:title "A failed call" :meta "A failure opens its run and its result."
      :state (f/open [f/read-call (assoc f/failed-call :open? true)] {:open-runs #{"t1"}})}
     {:title "A long result" :meta "Results scroll past 16rem."
      :state (f/open [(assoc f/grep-call :id "t1" :open? true :result f/long-result)] {:open-runs #{"t1"}})}]}

   {:id "replies" :group "Conversation" :label "Replies"
    :lede "Replies render Markdown, with code highlighted (Clojure, Gherkin and more)."
    :view :transcript
    :sections
    [{:title "Code" :state (f/open [{:role :assistant :text f/reply}])}
     {:title "Copy button" :meta "Hover or focus the code to reveal the copy button."
      :state (f/open [{:role :assistant :text f/reply}])}
     {:title "Gherkin and a list" :state (f/open [{:role :assistant :text f/gherkin-reply}])}
     {:title "Headings, links and quotes"
      :state (f/open [{:role :assistant :text "## Tonight\n\nThe [tide tables](https://example.com/tides) say high water at 21:40.\n\n> Keep the north lantern lit until the ferry docks.\n\n1. Refill the north lantern\n2. Log the fuel\n3. Check the fog horn"}])}]}

   {:id "working" :group "Conversation" :label "Working"
    :lede "The line under the conversation while the crew works: a playful line, or the ack once it arrives."
    :view :thinking
    :sections
    [{:title "Before the ack" :state (f/open [f/question] {:busy? true})}
     {:title "With the ack" :state (f/open [f/question] {:busy? true :ack (:text f/ack)})}]}

   {:id "composer" :group "Page" :label "Composer"
    :lede "Writing to the crew selected in the sidebar."
    :view :composer
    :sections
    [{:title "A new session" :state (f/state {})}
     {:title "An open session" :state (f/open [])}
     {:title "A draft of several lines" :state (f/open [] {:draft "Refill the north lantern.\nThen log the fuel."})}
     {:title "While the crew works" :state (f/open [] {:draft "And the south pier?" :busy? true})}]}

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
     {:title "All closed" :state (f/state {})}]}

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

   {:id "timestamps" :group "Proposals" :label "Timestamps"
    :lede "Sketch: a day divider when the day changes, a time label after a gap of more than 10 minutes, and the full time on hover (with the model note on replies). Times show in the reader's time zone. Tool runs, acks and notes get no label of their own."
    :view :proposal/timestamps
    :sections
    [{:title "A conversation today" :meta "Messages a minute or two apart share a label; the one 46 minutes later gets its own. Hover any message for its full time."
      :state (proposals/ts-state proposals/today-messages)}
     {:title "Across two days" :state (proposals/ts-state proposals/across-days)}
     {:title "Older history" :meta "Within the last week the divider names the weekday; older days show the date."
      :state (proposals/ts-state proposals/older)}
     {:title "A turn in progress" :state (proposals/ts-state proposals/in-progress {:busy? true})}]}])
