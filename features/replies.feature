Feature: Replies read like a page
  A crew's reply is markdown. The page renders it as formatted text instead
  of raw characters, colors the code in it, and never treats reply text as
  HTML (isaac-2k7h). These scenarios render Lido's page views directly
  (page state to hiccup, the same .cljc the browser runs); the browser specs
  cover the DOM.

  Scenario: markdown in a reply renders as formatted text
    Given the page holds a reply from "cordelia":
      """
      ## Garden report
      The **lettuce** is *crisp* and `ready`.
      - carrots
      - radishes
      > picked at dawn
      """
    When the page renders the conversation
    Then the page shows:
      | element    | text           |
      | h2         | Garden report  |
      | strong     | lettuce        |
      | em         | crisp          |
      | code       | ready          |
      | li         | carrots        |
      | li         | radishes       |
      | blockquote | picked at dawn |

  Scenario: a link in a reply opens in a new tab
    Given the page holds a reply from "cordelia":
      """
      The [seed catalog](https://example.com/seeds) has radishes.
      """
    When the page renders the conversation
    Then the page shows:
      | element | text         | href                      | target |
      | a       | seed catalog | https://example.com/seeds | _blank |

  Scenario: a fenced code block keeps its lines and colors its tokens
    Given the page holds a reply from "cordelia":
      """
      ```clojure
      (def harvest {:lettuce 3}) ; picked today
      ```
      """
    When the page renders the conversation
    Then the page shows:
      | element          | text                                      |
      | pre              | (def harvest {:lettuce 3}) ; picked today |
      | span.tok-keyword | :lettuce                                  |
      | span.tok-number  | 3                                         |
      | span.tok-comment | ; picked today                            |

  Scenario: a string in a code block is colored
    Given the page holds a reply from "cordelia":
      """
      ```js
      const veg = "kale";
      ```
      """
    When the page renders the conversation
    Then the page shows:
      | element         | text   |
      | span.tok-string | "kale" |

  Scenario: an unclosed fence still shows its code
    Given the page holds a reply from "cordelia":
      """
      ```
      (plant :beets)
      """
    When the page renders the conversation
    Then the page shows:
      | element | text           |
      | pre     | (plant :beets) |

  Scenario: HTML in a reply is shown as text, never as markup
    Given the page holds a reply from "cordelia":
      """
      <img src=x onerror=alert(1)> is not a turnip
      """
    When the page renders the conversation
    Then the page shows:
      | element | text                                         |
      | p       | <img src=x onerror=alert(1)> is not a turnip |
    And the page shows no "img" element

  Scenario: a code block has a copy button
    Given the page holds a reply from "cordelia":
      """
      ```clojure
      (def harvest {:lettuce 3})
      ```
      """
    When the page renders the conversation
    Then the page shows:
      | element          | text                       |
      | pre              | (def harvest {:lettuce 3}) |
      | button.copy-code | Copy                       |

  Scenario: a markdown table in a reply renders as a table
    Given the page holds a reply from "cordelia":
      """
      | File | Lines |
      |------|------:|
      | `src/garden.clj` | 42 |
      | src/seeds.clj | 7 |
      """
    When the page renders the conversation
    Then the page shows:
      | element | text           |
      | th      | File           |
      | th      | Lines          |
      | code    | src/garden.clj |
      | td      | src/seeds.clj  |
      | td      | 7              |

  @wip
  Scenario: a code block inside a numbered list stays a code block and the list keeps counting
    Given the page holds a reply from "cordelia":
      """
      1. Check the lantern:
         ```
         bb lantern --pier north
         ```
      2. Then log the fuel
      """
    When the page renders the conversation
    Then the page shows:
      | element | text                    |
      | pre     | bb lantern --pier north |
      | li      | Then log the fuel       |
