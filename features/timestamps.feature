Feature: Timestamps in the conversation
  Every message carries the time it was written, in UTC (`at`, ending in Z).
  The page shows times in the reader's time zone: a divider when the day
  changes ("Today · 12:58 PM"), a time label when a message comes more
  than 10 minutes after the one before. Nothing pops up on hover: it would
  cover what the reader is reading. Tool runs, acks and notes take a time
  but get no label of their own. Day
  names follow the page's clock, so "Today" becomes "Yesterday" at the
  reader's midnight without a reload; within a week the divider names the
  weekday, after that the date. Page scenarios render Lido's views
  directly (the same .cljc the browser runs).

  Scenario: each message carries its time in UTC
    Given an Isaac root at "target/test-state"
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |
    And the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And session "lido-beacon" has transcript:
      | type    | message.role | message.content    | timestamp            |
      | message | user         | Is the beacon lit? | 2026-12-07T19:58:00Z |
      | message | assistant    | Lit and steady.    | 2026-12-07T19:59:30Z |
    And the Isaac server is started
    When the client sends GET "/lido/api/sessions/lido-beacon"
    Then the response status is 200
    And the response JSON contains:
      | path          | expected               |
      | messages.0.at | "2026-12-07T19:58:00Z" |
      | messages.1.at | "2026-12-07T19:59:30Z" |

  Scenario: a day divider opens the day and a time label marks a gap
    Given the page has session "lido-beacon" open with "cordelia"
    And the page applies the action [:time-zone/set] with:
      """
      "America/Denver"
      """
    And the page applies the action [:time/tick] with:
      """
      1796679000000
      """
    And the page holds the messages:
      | role      | text                      | at                   |
      | user      | Is the beacon lit?        | 2026-12-07T19:58:00Z |
      | assistant | Lit and steady.           | 2026-12-07T19:59:00Z |
      | user      | Refill the north lantern. | 2026-12-07T20:49:00Z |
    When the page renders the conversation
    Then the page shows:
      | element         | text             |
      | div.day-divider | Today · 12:58 PM |
      | div.time-label  | 1:49 PM          |

  Scenario: the divider's day follows the clock without a reload
    Given the page has session "lido-beacon" open with "cordelia"
    And the page applies the action [:time-zone/set] with:
      """
      "America/Denver"
      """
    And the page holds the messages:
      | role | text               | at                   |
      | user | Is the beacon lit? | 2026-12-07T19:58:00Z |
    When the page applies the action [:time/tick] with:
      """
      1796742000000
      """
    Then the page shows:
      | element         | text                 |
      | div.day-divider | Yesterday · 12:58 PM |
    When the page applies the action [:time/tick] with:
      """
      1797012000000
      """
    Then the page shows:
      | element         | text              |
      | div.day-divider | Monday · 12:58 PM |
    When the page applies the action [:time/tick] with:
      """
      1797444000000
      """
    Then the page shows:
      | element         | text             |
      | div.day-divider | Dec 7 · 12:58 PM |
