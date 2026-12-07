(ns lido.proto.pages
  "The component pages: each part of the page in all its states. A page has
   sections; a section is one state, rendered by the real view (:view) from
   a mock page state (:state). Clicks apply the real actions to that
   section's own state. Add a section whenever a component gains a state,
   and keep old ones: the pages are the record of how each part looks."
  (:require [lido.proto.fixtures :as f]))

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
    :lede "Consecutive tool calls fold into one line. The reader picks how much shows in settings: hidden, collapsed (the default) or expanded."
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
     {:title "A long result" :meta "Results scroll past 18rem."
      :state (f/open [(assoc f/grep-call :id "t1" :open? true :result f/long-result)] {:open-runs #{"t1"}})}
     {:title "Setting: hidden" :state (f/open f/tools {:tool-display :hidden})}
     {:title "Setting: expanded" :state (f/open f/tools {:tool-display :expanded})}
     {:title "Candidate look: card" :look "card"
      :meta "Proposal. An opened run is one bordered card; a line between calls; results in a code panel."
      :state (f/open [f/read-call (assoc f/edit-call :open? true) (assoc f/failed-call :open? true)] {:open-runs #{"t1"}})}
     {:title "Candidate look: timeline" :look "timeline"
      :meta "Proposal. No box; calls hang off a thin line with a dot each; results in a rounded panel."
      :state (f/open [f/read-call (assoc f/edit-call :open? true) (assoc f/failed-call :open? true)] {:open-runs #{"t1"}})}
     {:title "Candidate look: chips" :look "chips"
      :meta "Proposal. The folded run is a pill; each call is its own small card; a result opens inside it."
      :state (f/open [f/read-call (assoc f/edit-call :open? true) (assoc f/failed-call :open? true)] {:open-runs #{"t1"}})}]}

   {:id "replies" :group "Conversation" :label "Replies"
    :lede "Replies render Markdown, with code highlighted (Clojure, Gherkin and more)."
    :view :transcript
    :sections
    [{:title "Code" :state (f/open [{:role :assistant :text f/reply}])}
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
    :lede "Where the reader writes. In a new session it carries the crew to talk to."
    :view :composer
    :sections
    [{:title "A new session" :state (f/state {})}
     {:title "A new session, picking the crew" :space 190 :state (f/state {:picker? true})}
     {:title "An open session" :state (f/open [])}
     {:title "A draft of several lines" :state (f/open [] {:draft "Refill the north lantern.\nThen log the fuel.\nThen check the fog horn."})}
     {:title "While the crew works" :meta "Send is off until the turn ends."
      :state (f/open [] {:draft "And the south pier?" :busy? true})}]}

   {:id "sidebar" :group "Page" :label "Sidebar"
    :lede "The sessions down the left. (The crew sidebar is coming; its states land here when it does.)"
    :view :sessions
    :sections
    [{:title "Sessions, one open" :state (f/state {:current "lido-beacon"})}
     {:title "The open session working" :state (f/state {:current "lido-beacon" :busy? true})}
     {:title "Searching" :state (f/state {:search "lantern" :sessions [(nth f/sessions 2)]})}
     {:title "No sessions" :state (f/state {:sessions []})}]}

   {:id "top-bar" :group "Page" :label "Top bar and settings"
    :lede "The bar across the top, and the settings sheet it opens. Desktop only here: the page's layout follows the window, so phone width is on Screens."
    :view :page
    :sections
    [{:title "Top bar" :height 72 :state (f/open [f/question])}
     {:title "User menu open" :height 200 :state (f/open [f/question] {:user-menu-open? true})}
     {:title "Settings open" :height 560 :state (f/open [f/question] {:settings-open? true})}]}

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

   {:id "crew-sidebar" :group "Proposals" :label "Crew sidebar"
    :lede "Sketch of the crew sidebar (bean coming): crews by latest activity, one open at a time with its five newest sessions from every comm, Show more, and a New session button per crew. The top New session goes to the default crew."
    :view :proposal/crew-sidebar
    :sections
    [{:title "A crew open, with more sessions" :state {:open "cordelia" :current "lido-beacon" :more? true}}
     {:title "The open session working" :state {:open "cordelia" :current "lido-beacon" :more? true :busy? true}}
     {:title "A crew with one session" :state {:open "atticus"}}
     {:title "A crew with none" :state {:open "bramble"}}
     {:title "All closed" :state {}}]}])
