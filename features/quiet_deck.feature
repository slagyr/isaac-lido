Feature: A quieter deck
  Tool calls are background: a run of consecutive calls folds into one quiet
  line the reader can open. How much tool detail shows is the reader's
  choice: hidden, collapsed (the default) or expanded. The page's flavor
  text comes from the host's :lido :text config, with defaults for anything
  unset (isaac-mo8p). Page scenarios render Lido's views directly (the same
  .cljc the browser runs); the browser specs cover the DOM.

  Background:
    Given an Isaac root at "target/test-state"

  @wip
  Scenario: the page text has defaults when the host sets none
    Given the Isaac server is started
    When the client sends GET "/lido/api/settings"
    Then the response status is 200
    And the response JSON contains:
      | path            | expected                               |
      | text.title      | "Lido"                                 |
      | text.greeting   | "Good {part-of-day}"                   |
      | text.empty-line | "{crew} is here. What's on your mind?" |
      | text.placeholder | "Say something to the crew…"           |
      | text.starters.0 | "What did the crew get done today?"    |
      | text.starters.1 | "Anything waiting on me?"              |
      | text.starters.2 | "Surprise me"                          |
      | text.thinking.0 | "{crew} is working…"                   |
      | text.thinking.1 | "{crew} is thinking…"                  |
      | text.thinking.2 | "{crew} is looking around…"            |

  @wip
  Scenario: the host's text replaces the defaults it names
    Given config:
      | lido.text.title       | Galley                         |
      | lido.text.placeholder | What's cooking?                |
      | lido.text.thinking    | ["{crew} is stirring the pot…"] |
    And the Isaac server is started
    When the client sends GET "/lido/api/settings"
    Then the response status is 200
    And the response JSON contains:
      | path             | expected                         |
      | text.title       | "Galley"                         |
      | text.placeholder | "What's cooking?"                |
      | text.thinking.0  | "{crew} is stirring the pot…"    |
      | text.greeting    | "Good {part-of-day}"             |

  @wip
  Scenario: consecutive tool calls fold into one collapsed line
    Given the page has session "lido-beacon" open with "cordelia"
    And the page holds the messages:
      | role      | id | tool      | summary            | status | text             |
      | user      |    |           |                    |        | Where's the kale? |
      | tool      | t1 | fs__read  | read garden.txt    | ok     |                  |
      | tool      | t2 | fs__grep  | grep "kale" in src | ok     |                  |
      | tool      | t3 | exec__run | ls seeds           | ok     |                  |
      | assistant |    |           |                    |        | Bed three.       |
    When the page renders the conversation
    Then the page shows:
      | element         | text                                              |
      | button.tool-run | ▸ 3 tools: read garden.txt, grep "kale" in src, … |
    And the page shows no "li.tool-call" element

  @wip
  Scenario: opening a folded line lists each call
    Given the page has session "lido-beacon" open with "cordelia"
    And the page holds the messages:
      | role | id | tool     | summary            | status |
      | tool | t1 | fs__read | read garden.txt    | ok     |
      | tool | t2 | fs__grep | grep "kale" in src | ok     |
    When the page applies the action [:tool-run/toggle "t1"]
    Then the page shows:
      | element      | text               |
      | li.tool-call | read garden.txt    |
      | li.tool-call | grep "kale" in src |

  @wip
  Scenario: a failed call opens its line and is marked
    Given the page has session "lido-beacon" open with "cordelia"
    And the page holds the messages:
      | role | id | tool      | summary            | status |
      | tool | t1 | fs__read  | read garden.txt    | ok     |
      | tool | t2 | exec__run | rm -rf /greenhouse | error  |
    When the page renders the conversation
    Then the page shows:
      | element             | text               |
      | li.tool-call.failed | rm -rf /greenhouse |

  @wip
  Scenario: with tools hidden, the page shows only how many were used
    Given the page has session "lido-beacon" open with "cordelia"
    And the page's tool display is "hidden"
    And the page holds the messages:
      | role | id | tool     | summary            | status |
      | tool | t1 | fs__read | read garden.txt    | ok     |
      | tool | t2 | fs__grep | grep "kale" in src | ok     |
    When the page renders the conversation
    Then the page shows:
      | element         | text         |
      | span.tool-count | used 2 tools |
    And the page shows no "button.tool-run" element

  @wip
  Scenario: with tools expanded, every call shows without opening
    Given the page has session "lido-beacon" open with "cordelia"
    And the page's tool display is "expanded"
    And the page holds the messages:
      | role | id | tool     | summary            | status |
      | tool | t1 | fs__read | read garden.txt    | ok     |
      | tool | t2 | fs__grep | grep "kale" in src | ok     |
    When the page renders the conversation
    Then the page shows:
      | element      | text               |
      | li.tool-call | read garden.txt    |
      | li.tool-call | grep "kale" in src |
