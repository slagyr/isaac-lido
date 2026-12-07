Feature: Talking in a session from Lido
  Lido is an Isaac comm. Sending a message in a session starts a turn with
  Lido as its comm, and the turn's events (the reply, tool calls, the turn's
  start and end) go out on Lido's event stream, which every open page reads.
  A tool call carries a one-line summary of what it does, and its result
  says how it ended; reopening a session shows its tool calls too.
  Lido may send into any session, including one another comm started; that
  turn's reply goes to Lido (isaac-k2nf).

  Background:
    Given an Isaac root at "target/test-state"
    And config:
      | defaults.frequencies.crew | cordelia |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |

  Scenario: a message sent in a session streams the crew's reply back to the page
    Given the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the following model responses are queued:
      | type | content         | model |
      | text | Lit and steady. | echo  |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Is the beacon lit?"}
      """
    Then the response status is 202
    And the Lido event stream delivers:
      | type       | session     | text            |
      | turn-start | lido-beacon |                 |
      | reply      | lido-beacon | Lit and steady. |
      | turn-end   | lido-beacon |                 |
    And session "lido-beacon" has transcript matching:
      | type    | message.role | message.content    |
      | message | user         | Is the beacon lit? |
      | message | assistant    | Lit and steady.    |

  Scenario: tool calls show on the stream with a summary and how they ended
    Given the crew "cordelia" allows tools: "fs/grep"
    And the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And a file "src/garden.txt" exists in the session working directory with content "lettuce and carrots"
    And the following model responses are queued:
      | type     | tool_call | arguments                          | content  | model |
      | toolCall | fs__grep  | {"pattern":"lettuce","path":"src"} |          | echo  |
      | text     |           |                                    | found it | echo  |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Find the lettuce"}
      """
    Then the response status is 202
    And the Lido event stream delivers:
      | type        | session     | tool     | summary               | status | text     |
      | tool-call   | lido-beacon | fs__grep | grep "lettuce" in src |        |          |
      | tool-result | lido-beacon | fs__grep |                       | ok     |          |
      | reply       | lido-beacon |          |                       |        | found it |
      | turn-end    | lido-beacon |          |                       |        |          |
    When the client sends GET "/lido/api/sessions/lido-beacon"
    Then the response status is 200
    And the response JSON contains:
      | path              | expected           |
      | messages.0.role   | "user"             |
      | messages.0.text   | "Find the lettuce" |
      | messages.1.role   | "tool"             |
      | messages.1.tool   | "fs__grep"         |
      | messages.1.status | "ok"               |
      | messages.2.role   | "assistant"        |
      | messages.2.text   | "found it"         |

  Scenario: Lido can talk in a session another comm started
    Given the following sessions exist:
      | name        | crew     |
      | discord-417 | cordelia |
    And the following model responses are queued:
      | type | content         | model |
      | text | Aye, from Lido. | echo  |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/discord-417/messages" with body:
      """
      {"text": "Ahoy from the lido deck"}
      """
    Then the response status is 202
    And the Lido event stream delivers:
      | type     | session     | text            |
      | reply    | discord-417 | Aye, from Lido. |
      | turn-end | discord-417 |                 |

  Scenario: a message needs a session that exists and some text
    Given the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the Isaac server is started
    When the client sends POST "/lido/api/sessions/nowhere-9/messages" with body:
      """
      {"text": "Anyone there?"}
      """
    Then the response status is 404
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "   "}
      """
    Then the response status is 400
    And the response JSON contains:
      | path  | expected               |
      | error | "a message needs text" |

  Scenario: the dispatcher's ack reaches the page before the reply
    Given the isaac EDN file "config/models/quick.edn" exists with:
      | path           | value      |
      | model          | quick-wire |
      | provider       | grover     |
      | context-window | 16384      |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path                  | value |
      | dispatch.dispatcher   | quick |
      | dispatch.ack          | true  |
      | dispatch.ack-delay-ms | 0     |
    And the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the following model responses are queued:
      | type | content                                     | model      |
      | text | {"ack": "On it, checking the beacon logs."} | quick-wire |
      | text | Lit since dusk.                             | echo       |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Check the beacon logs"}
      """
    Then the response status is 202
    And the Lido event stream delivers:
      | type       | session     | kind         | text                             |
      | turn-start | lido-beacon |              |                                  |
      | bulletin   | lido-beacon | dispatch/ack | On it, checking the beacon logs. |
      | reply      | lido-beacon |              | Lit since dusk.                  |
      | turn-end   | lido-beacon |              |                                  |

  Scenario: the turn's end names the model that answered
    Given the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the following model responses are queued:
      | type | content         | model |
      | text | Lit and steady. | echo  |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Is the beacon lit?"}
      """
    Then the response status is 202
    And the Lido event stream delivers:
      | type     | session     | model |
      | reply    | lido-beacon |       |
      | turn-end | lido-beacon | echo  |

  Scenario: a dispatched turn's end says the dispatcher picked the model and why
    Given the isaac EDN file "config/models/quick.edn" exists with:
      | path           | value      |
      | model          | quick-wire |
      | provider       | grover     |
      | context-window | 16384      |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path                | value   |
      | dispatch.dispatcher | quick   |
      | dispatch.candidates | [:echo] |
    And the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the following model responses are queued:
      | type | content                                                     | model      |
      | text | {"target": {"model": "echo"}, "reason": "a plain question"} | quick-wire |
      | text | Lit and steady.                                             | echo       |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Is the beacon lit?"}
      """
    Then the response status is 202
    And the Lido event stream delivers:
      | type     | session     | model | dispatch | reason           |
      | reply    | lido-beacon |       |          |                  |
      | turn-end | lido-beacon | echo  | routed   | a plain question |

  Scenario: the first message of a new session shows right away
    Given the page applies the action [:crews/loaded] with:
      """
      {:crews ["cordelia"] :default "cordelia"}
      """
    And the composer holds the draft "Any beans waiting on me?"
    When the page applies the action [:message/send]
    And the page applies the action [:session/created] with:
      """
      {:id "lido-new" :crew "cordelia" :label "New session"}
      """
    Then the page shows:
      | element          | text                     |
      | div.message.user | Any beans waiting on me? |
