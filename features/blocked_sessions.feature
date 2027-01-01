Feature: A blocked session says so and can be unblocked
  When a conversation is too long and Isaac can't shorten it three times in a
  row, the session takes no more turns. A message sent to it stays in the
  conversation, unanswered. Lido says so above the message box and offers
  Unblock, which gives the session its whole budget of attempts again. The
  reader then sends their message again. Page scenarios render Lido's views
  directly (the same .cljc the browser runs).

  Background:
    Given an Isaac root at "target/test-state"
    And config:
      | defaults.frequencies.crew | cordelia |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |
    And the following sessions exist:
      | name        | crew     | origin.kind | block.reason       | compaction.consecutive-failures |
      | lido-beacon | cordelia | lido        | :compaction-failed | 3                               |

  @wip
  Scenario: opening a blocked session says it is blocked
    Given the Isaac server is started
    When the client sends GET "/lido/api/sessions/lido-beacon"
    Then the response JSON contains:
      | path    | expected            |
      | blocked | "compaction-failed" |

  @wip
  Scenario: a message to a blocked session tells the open page
    Given the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Is the beacon lit?"}
      """
    Then the Lido event stream delivers:
      | type     | session     | blocked           |
      | turn-end | lido-beacon | compaction-failed |

  @wip
  Scenario: the page shows why, with a button that unblocks the session
    Given the page has session "lido-beacon" open with "cordelia"
    When the page receives the stream event:
      | type     | session     | blocked           |
      | turn-end | lido-beacon | compaction-failed |
    Then the page shows:
      | element        | text                                                                                                                               |
      | p.blocked-text | This session is blocked. Cordelia couldn't shorten the conversation, so it can't answer. Unblock it, then send your message again. |
      | button.unblock | Unblock                                                                                                                            |
    When the page applies the action [:session/unblock "lido-beacon"]
    Then the page shows no "div.blocked-notice" element

  @wip
  Scenario: after unblocking, the next message is answered
    Given the following model responses are queued:
      | type | content         | model |
      | text | Lit and steady. | echo  |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/unblock" with body:
      """
      {}
      """
    Then the response status is 200
    And the response JSON contains:
      | path      | expected |
      | unblocked | true     |
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Is the beacon lit?"}
      """
    Then the Lido event stream delivers:
      | type     | session     | text            |
      | reply    | lido-beacon | Lit and steady. |
      | turn-end | lido-beacon |                 |
