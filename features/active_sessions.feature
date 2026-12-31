Feature: The sidebar shows which sessions are busy and which wait for you
  A session is working while a turn runs in it. It is in the background when
  no turn runs but a command or sub-agent it started still does. It is your
  turn when it finished or failed, nothing it started is still running, and
  you have not looked since. Otherwise it is quiet. A small icon on a
  session's row, and on its crew's, says which. The open session shows what
  runs in the background as chips beneath the message box. Only sessions
  started in Lido, or written to from it, can be your turn, so cron jobs and
  bean workers do not ask for the reader. Looking at a session clears it.

  Background:
    Given an Isaac root at "target/test-state"
    And config:
      | defaults.frequencies.crew | cordelia |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |
    And the crew "cordelia" allows tools: "exec/run"
    And the following sessions exist:
      | name        | crew     | origin.kind | title        |
      | lido-beacon | cordelia | lido        | Beacon watch |
      | lido-harbor | cordelia | lido        | Harbor watch |

  Scenario: a session with a turn running is working
    Given the following model responses are queued:
      | type | content         | model |
      | text | Lit and steady. | echo  |
    And grover holds its next reply for 1500 ms
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Is the beacon lit?"}
      """
    Then the Lido event stream delivers:
      | type       | session     |
      | turn-start | lido-beacon |
    When the client sends GET "/lido/api/crews"
    Then the response JSON contains:
      | path           | expected       |
      | active.0.id    | "lido-beacon"  |
      | active.0.label | "Beacon watch" |
      | active.0.crew  | "cordelia"     |
      | active.0.state | "working"      |

  Scenario: a background command keeps its session busy after the turn ends
    Given the following model responses are queued:
      | type     | tool_call | arguments                                               | content               | model |
      | toolCall | exec__run | {"command": "sleep 2; echo dry", "background": true}    |                       | echo  |
      | text     |           |                                                         | Checking the bilge.   | echo  |
      | text     |           |                                                         | The bilge is dry.     | echo  |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Check the bilge"}
      """
    Then the Lido event stream delivers:
      | type     | session     | text                |
      | reply    | lido-beacon | Checking the bilge. |
      | turn-end | lido-beacon |                     |
    When the client sends GET "/lido/api/crews"
    Then the response JSON contains:
      | path                        | expected            |
      | active.0.id                 | "lido-beacon"       |
      | active.0.state              | "background"        |
      | active.0.commands.0.command | "sleep 2; echo dry" |
    And the Lido event stream delivers:
      | type     | session     | text              |
      | reply    | lido-beacon | The bilge is dry. |
      | turn-end | lido-beacon |                   |
    When the client sends GET "/lido/api/crews"
    Then the response JSON contains:
      | path           | expected      |
      | active.0.id    | "lido-beacon" |
      | active.0.state | "your-turn"   |

  Scenario: looking at a session clears it, and leaves the others waiting
    Given the following model responses are queued:
      | type | content          | model |
      | text | Lit and steady.  | echo  |
      | text | All ships moored | echo  |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-harbor/messages" with body:
      """
      {"text": "Any ships out?"}
      """
    Then the Lido event stream delivers:
      | type     | session     |
      | turn-end | lido-harbor |
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Is the beacon lit?"}
      """
    Then the Lido event stream delivers:
      | type     | session     |
      | turn-end | lido-beacon |
    When the client sends GET "/lido/api/crews"
    Then the response JSON contains:
      | path           | expected      |
      | active.0.id    | "lido-beacon" |
      | active.0.state | "your-turn"   |
      | active.1.id    | "lido-harbor" |
      | active.1.state | "your-turn"   |
    When the client sends POST "/lido/api/sessions/lido-beacon/seen" with body:
      """
      {}
      """
    And the client sends GET "/lido/api/crews"
    Then the response JSON contains:
      | path           | expected      |
      | active.0.id    | "lido-harbor" |
      | active.0.state | "your-turn"   |

  @wip
  Scenario: a session you only looked at does not wait for you
    Given the following sessions exist:
      | name    | crew     | origin.kind | title         |
      | nightly | cordelia | cron        | Nightly watch |
    And the isaac EDN file "config/models/echo.edn" exists with:
      | path           | value  |
      | model          | echo   |
      | provider       | grover |
      | context-window | 32768  |
    And the following model responses are queued:
      | type | content         | model |
      | text | All quiet.      | echo  |
      | text | Quiet since six | echo  |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends GET "/lido/api/sessions/nightly"
    Then the response status is 200
    When the user sends "Look around" on session "nightly"
    Then the Lido event stream delivers:
      | type     | session | text       |
      | reply    | nightly | All quiet. |
      | turn-end | nightly |            |
    When the client sends GET "/lido/api/crews"
    Then the response JSON contains:
      | path        | expected |
      | active.0.id | null     |
    When the client sends POST "/lido/api/sessions/nightly/messages" with body:
      """
      {"text": "Since when?"}
      """
    Then the Lido event stream delivers:
      | type     | session | text            |
      | reply    | nightly | Quiet since six |
      | turn-end | nightly |                 |
    When the client sends GET "/lido/api/crews"
    Then the response JSON contains:
      | path           | expected    |
      | active.0.id    | "nightly"   |
      | active.0.state | "your-turn" |

  Scenario: a crew shows an icon for each thing its sessions are doing
    When the page applies the action [:crews/loaded] with:
      """
      {:crews ["cordelia" "atticus"] :default "cordelia"
       :active [{:id "lido-harbor" :label "Harbor watch" :crew "cordelia" :state "your-turn"}
                {:id "lido-galley" :label "Galley stores" :crew "atticus" :state "your-turn" :failed true}
                {:id "lido-beacon" :label "Beacon watch" :crew "atticus" :state "working" :started "2026-12-31T19:00:00Z"}
                {:id "lido-anchor" :label "Anchor watch" :crew "atticus" :state "working" :started "2026-12-31T19:00:30Z"}
                {:id "lido-bilge" :label "Bilge check" :crew "cordelia" :state "background"
                 :commands [{:id "exec-1" :command "bb ci" :started "2026-12-31T19:01:20Z"}]}]}
      """
    Then the page shows:
      | element                   | text                        |
      | span.row-state.your-turn  | 1 your turn                 |
      | span.row-state.background | 1 running in the background |
      | span.row-state.failed     | 1 failed, your turn         |
      | span.row-state.working    | 2 working                   |

  Scenario: each session under its crew shows its own state, even one too old to be listed
    Given the page applies the action [:crews/loaded] with:
      """
      {:crews ["cordelia"] :default "cordelia"
       :active [{:id "lido-harbor" :label "Harbor watch" :crew "cordelia" :state "your-turn"}
                {:id "lido-galley" :label "Galley stores" :crew "cordelia" :state "your-turn" :failed true}
                {:id "lido-beacon" :label "Beacon watch" :crew "cordelia" :state "working" :started "2026-12-31T19:00:00Z"}
                {:id "lido-bilge" :label "Bilge check" :crew "cordelia" :state "background"
                 :commands [{:id "exec-1" :command "bb ci" :started "2026-12-31T19:01:20Z"}]
                 :subagents [{:id "scout-7" :label "Fetch the tide tables" :started "2026-12-31T19:01:00Z"}]}]}
      """
    When the page applies the action [:crew/open "cordelia"]
    And the page applies the action [:crew-sessions/loaded] with:
      """
      {:crew "cordelia" :more true
       :sessions [{:id "lido-harbor" :label "Harbor watch" :crew "cordelia"}
                  {:id "lido-galley" :label "Galley stores" :crew "cordelia"}
                  {:id "lido-beacon" :label "Beacon watch" :crew "cordelia"}]}
      """
    Then the page shows:
      | element                   | text                   |
      | span.row-state.your-turn  | Your turn              |
      | span.row-state.failed     | Your turn · failed     |
      | span.row-state.working    | Working                |
      | span.session-title        | Bilge check            |
      | span.row-state.background | 1 command, 1 sub-agent |

  Scenario: the button that opens a hidden sidebar shows the most pressing state
    Given the page applies the action [:crews/loaded] with:
      """
      {:crews ["cordelia"] :default "cordelia"
       :active [{:id "lido-harbor" :label "Harbor watch" :crew "cordelia" :state "your-turn"}
                {:id "lido-beacon" :label "Beacon watch" :crew "cordelia" :state "working" :started "2026-12-31T19:00:00Z"}]}
      """
    When the page applies the action [:sidebar/toggle]
    Then the page shows:
      | element          | text        |
      | span.hidden-mark | 1 your turn |

  Scenario: the open session shows its background commands beneath the message box
    Given the page has session "lido-bilge" open with "cordelia"
    And the page applies the action [:time/tick] with:
      """
      1798743720000
      """
    When the page applies the action [:stream/event] with:
      """
      {:type "active"
       :active [{:id "lido-bilge" :label "Bilge check" :crew "cordelia" :state "background"
                 :commands [{:id "exec-1" :command "bb ci" :started "2026-12-31T19:01:20Z"}]}]}
      """
    Then the page shows:
      | element              | text   |
      | span.command-label   | bb ci  |
      | span.command-elapsed | 40s    |

  Scenario: more than three things in the background fold into one line that opens
    Given the page has session "lido-bilge" open with "cordelia"
    When the page applies the action [:session/loaded] with:
      """
      {:crew "cordelia" :messages []
       :subagents [{:id "scout-1" :label "Fetch the tide tables" :status "running"}
                   {:id "scout-2" :label "Read the fuel log" :status "failed"}
                   {:id "scout-3" :label "Count the gulls" :status "done"}]}
      """
    And the page applies the action [:stream/event] with:
      """
      {:type "active"
       :active [{:id "lido-bilge" :label "Bilge check" :crew "cordelia" :state "background"
                 :commands [{:id "exec-1" :command "bb ci" :started "2026-12-31T19:01:20Z"}]
                 :subagents [{:id "scout-1" :label "Fetch the tide tables" :started "2026-12-31T19:01:00Z"}]}]}
      """
    Then the page shows:
      | element           | text                                               |
      | span.helpers-text | 1 command, 1 sub-agent running · 1 failed · 1 done |
    When the page applies the action [:tool-run/toggle "helpers"]
    Then the page shows:
      | element             | text                  |
      | span.command-label  | bb ci                 |
      | span.subagent-label | Fetch the tide tables |
      | span.subagent-label | Read the fuel log     |
      | span.subagent-label | Count the gulls       |
