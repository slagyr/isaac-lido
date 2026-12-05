Feature: Talking in a session from Lido
  Lido is an Isaac comm. Sending a message in a session starts a turn with
  Lido as its comm, and the turn's events (the reply, tool calls, the turn's
  start and end) go out on Lido's event stream, which every open page reads.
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

  @wip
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

  @wip
  Scenario: tool calls show on the stream as the turn runs
    Given the crew "cordelia" allows tools: "fs/grep"
    And the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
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
      | type        | session     | tool     | text     |
      | tool-call   | lido-beacon | fs__grep |          |
      | tool-result | lido-beacon | fs__grep |          |
      | reply       | lido-beacon |          | found it |
      | turn-end    | lido-beacon |          |          |

  @wip
  Scenario: Lido can talk in a session another comm started
    Given the following sessions exist:
      | name        | crew     |
      | discord-417 | cordelia |
    And the following model responses are queued:
      | type | content          | model |
      | text | Aye, from Lido.  | echo  |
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

  @wip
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
      | path  | expected                |
      | error | "a message needs text" |
