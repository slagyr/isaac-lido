Feature: A crew's thinking is there to open, like its tool calls
  Thinking, and the summaries some models send in place of what they write
  between tool calls, is the crew at work. It folds away with the tool calls
  around it. Opening that line lists each piece in order, and opening a piece
  shows its text (isaac-nczk).

  Background:
    Given an Isaac root at "target/test-state"

  @wip
  Scenario: thinking reaches the page live and again on reopening
    Given config:
      | defaults.frequencies.crew | cordelia |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |
    And the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the following model responses are queued:
      | type | content      | model | reasoning.summary    |
      | text | All is well. | echo  | Start with the lens. |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Check the beacon"}
      """
    Then the Lido event stream delivers:
      | type     | session     | text                 |
      | thinking | lido-beacon | Start with the lens. |
      | reply    | lido-beacon | All is well.         |
      | turn-end | lido-beacon |                      |
    When the client sends GET "/lido/api/sessions/lido-beacon"
    Then the response JSON contains:
      | path            | expected               |
      | messages.1.role | "thinking"             |
      | messages.1.text | "Start with the lens." |
      | messages.2.text | "All is well."         |

  @wip
  Scenario: thinking folds into the same closed line as the tool calls around it
    Given the page has session "lido-beacon" open with "cordelia"
    And the page holds the messages:
      | role     | id | tool     | summary            | status | text                 |
      | tool     | t1 | fs__read | read garden.txt    | ok     |                      |
      | thinking | k1 |          |                    |        | Now look in the shed |
      | tool     | t2 | fs__grep | grep "kale" in src | ok     |                      |
    When the page renders the conversation
    Then the page shows:
      | element         | text                                           |
      | button.tool-run | ▸ 2 tools: read garden.txt, grep "kale" in src |
    And the page shows no "li.thought" element

  @wip
  Scenario: thinking with no tools beside it is one closed line
    Given the page has session "lido-beacon" open with "cordelia"
    And the page holds the messages:
      | role      | id | text                  |
      | thinking  | k1 | The shed comes first. |
      | assistant |    | Bed three.            |
    When the page renders the conversation
    Then the page shows:
      | element         | text       |
      | button.tool-run | ▸ Thinking |
    And the page shows no "li.thought" element

  @wip
  Scenario: an opened line lists the thinking in its place, still closed
    Given the page has session "lido-beacon" open with "cordelia"
    And the page holds the messages:
      | role     | id | tool     | summary         | status | text                 |
      | tool     | t1 | fs__read | read garden.txt | ok     |                      |
      | thinking | k1 |          |                 |        | Now look in the shed |
    When the page applies the action [:tool-run/toggle "t1"]
    Then the page shows:
      | element      | text            |
      | li.tool-call | read garden.txt |
      | li.thought  | Thinking        |
    And the page shows no "div.thought-text" element

  @wip
  Scenario: opening a piece of thinking shows its text
    Given the page has session "lido-beacon" open with "cordelia"
    And the page holds the messages:
      | role     | id | tool     | summary         | status | text                 |
      | tool     | t1 | fs__read | read garden.txt | ok     |                      |
      | thinking | k1 |          |                 |        | Now look in the shed |
    When the page applies the action [:tool-run/toggle "t1"]
    And the page applies the action [:tool/toggle "k1"]
    Then the page shows:
      | element           | text                 |
      | div.thought-text | Now look in the shed |
