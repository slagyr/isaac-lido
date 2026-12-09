Feature: Timestamps in the conversation
  Every message carries the time it was written, in UTC (`at`, ending in Z).
  The final reply of each turn ends with a small line: when it was written,
  in the reader's time zone, the model that wrote it, how long the turn took
  from the reader's message, and the tokens it used ("1:50 PM · sprint · 1m
  · 18k tokens"). Today shows the time alone; earlier days add "Yesterday", the
  weekday within a week, or the date, and the day follows the page's clock
  without a reload. Only the final reply records its model, so replies
  written mid-turn get no line. Nothing pops up on hover: it would cover
  what the reader is reading. Page scenarios render Lido's views directly
  (the same .cljc the browser runs).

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

  Scenario: a turn's final reply carries the model that wrote it
    Given an Isaac root at "target/test-state"
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |
    And the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And session "lido-beacon" has transcript:
      | type    | message.role | message.content         | message.model | timestamp            |
      | message | user         | Is the beacon lit?      |               | 2026-12-07T19:58:00Z |
      | message | assistant    | Checking the log first. |               | 2026-12-07T19:58:10Z |
      | message | assistant    | Lit and steady.         | sprint        | 2026-12-07T19:59:30Z |
    And the Isaac server is started
    When the client sends GET "/lido/api/sessions/lido-beacon"
    Then the response status is 200
    And the response JSON contains:
      | path             | expected          |
      | messages.2.text  | "Lit and steady." |
      | messages.2.model | "sprint"          |

  Scenario: each turn's final reply ends with its time and model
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
      | role      | text                      | model  | tokens | at                   |
      | user      | Is the beacon lit?        |        |        | 2026-12-07T19:58:00Z |
      | assistant | Checking the log first.   |        |        | 2026-12-07T19:58:10Z |
      | assistant | Lit and steady.           | sprint | 18342  | 2026-12-07T19:59:30Z |
      | user      | Refill the north lantern. |        |        | 2026-12-07T20:49:00Z |
      | assistant | Refilled.                 | sprint | 4210   | 2026-12-07T21:52:05Z |
    When the page renders the conversation
    Then the page shows:
      | element        | text                                    |
      | div.reply-meta | 12:59 PM · sprint · 1m 30s · 18k tokens |
      | div.reply-meta | 2:52 PM · sprint · 1h 3m · 4.2k tokens  |

  Scenario: the line's day follows the clock without a reload
    Given the page has session "lido-beacon" open with "cordelia"
    And the page applies the action [:time-zone/set] with:
      """
      "America/Denver"
      """
    And the page holds the messages:
      | role      | text            | model  | at                   |
      | assistant | Lit and steady. | sprint | 2026-12-07T19:58:00Z |
    When the page applies the action [:time/tick] with:
      """
      1796742000000
      """
    Then the page shows:
      | element        | text                        |
      | div.reply-meta | Yesterday 12:58 PM · sprint |
    When the page applies the action [:time/tick] with:
      """
      1797012000000
      """
    Then the page shows:
      | element        | text                     |
      | div.reply-meta | Monday 12:58 PM · sprint |
    When the page applies the action [:time/tick] with:
      """
      1797444000000
      """
    Then the page shows:
      | element        | text                    |
      | div.reply-meta | Dec 7 12:58 PM · sprint |
