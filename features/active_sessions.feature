Feature: The sidebar shows which sessions are busy and which wait for you
  A session is working while a turn runs in it. It is in the background when
  no turn runs but a command or sub-agent it started still does. It is your
  turn when it finished or failed, nothing it started is still running, and
  you have not looked since. Otherwise it is quiet. The sidebar's Active list
  holds every session that is not quiet, your turn first. Only sessions
  started or opened in Lido can be your turn, so cron jobs and bean workers
  do not fill the list. Looking at a session clears it.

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

  @wip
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

  @wip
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

  @wip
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
  Scenario: the Active list says what each session is doing
    Given the page applies the action [:time/tick] with:
      """
      1798743720000
      """
    When the page applies the action [:crews/loaded] with:
      """
      {:crews ["cordelia"] :default "cordelia"
       :active [{:id "lido-harbor" :label "Harbor watch" :crew "cordelia" :state "your-turn"}
                {:id "lido-galley" :label "Galley stores" :crew "cordelia" :state "your-turn" :failed true}
                {:id "lido-beacon" :label "Beacon watch" :crew "cordelia" :state "working" :started "2026-12-31T19:00:00Z"}
                {:id "lido-bilge" :label "Bilge check" :crew "cordelia" :state "background"
                 :commands [{:id "exec-1" :command "bb ci" :started "2026-12-31T19:01:20Z"}]
                 :subagents [{:id "scout-7" :label "Fetch the tide tables" :started "2026-12-31T19:01:00Z"}]}]}
      """
    Then the page shows:
      | element            | text                              |
      | span.session-title | Harbor watch                      |
      | small.active-state | Your turn                         |
      | small.active-state | Your turn · failed                |
      | small.active-state | Working · 2m                      |
      | small.active-state | 1 command, 1 sub-agent · 1m       |

  @wip
  Scenario: a session under its crew shows the same state
    Given the page applies the action [:crews/loaded] with:
      """
      {:crews ["cordelia"] :default "cordelia"
       :active [{:id "lido-harbor" :label "Harbor watch" :crew "cordelia" :state "your-turn"}]}
      """
    When the page applies the action [:crew/open "cordelia"]
    And the page applies the action [:crew-sessions/loaded] with:
      """
      {:crew "cordelia" :sessions [{:id "lido-harbor" :label "Harbor watch" :crew "cordelia"}]}
      """
    Then the page shows:
      | element                  | text      |
      | span.row-state.your-turn | Your turn |

  @wip
  Scenario: the open session shows its background commands above the message box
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
