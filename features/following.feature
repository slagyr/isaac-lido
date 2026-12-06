Feature: The conversation follows new messages
  The composer grows with what's typed or pasted, up to a cap, and the
  conversation stays pinned to its newest message while the reader is at the
  bottom. A reader who scrolled up to read is left in place, with a button
  back down (isaac-sefp). These scenarios drive Lido's page actions and views
  directly (the same .cljc the browser runs); the browser specs cover the
  real scrolling and resizing.

  @wip
  Scenario Outline: the composer grows with its draft, up to 12 lines
    Given the page has session "lido-beacon" open with "cordelia"
    And the composer holds a draft of <lines> lines
    When the page renders the composer
    Then the composer's textarea has <rows> rows

    Examples:
      | lines | rows |
      | 1     | 1    |
      | 5     | 5    |
      | 30    | 12   |

  @wip
  Scenario: the composer shrinks back after sending
    Given the page has session "lido-beacon" open with "cordelia"
    And the composer holds a draft of 5 lines
    When the page applies the action [:message/send]
    Then the composer's textarea has 1 rows

  @wip
  Scenario: a reader at the bottom keeps following the reply
    Given the page has session "lido-beacon" open with "cordelia"
    And the reader is 60 px from the bottom of the conversation
    When the page receives the stream event:
      | type  | session     | text            |
      | reply | lido-beacon | Lit and steady. |
    Then the conversation is pinned to the bottom
    And the page shows no "button.new-messages" element

  @wip
  Scenario: a reader who scrolled up is left in place and offered a way down
    Given the page has session "lido-beacon" open with "cordelia"
    And the reader is 400 px from the bottom of the conversation
    When the page receives the stream event:
      | type  | session     | text            |
      | reply | lido-beacon | Lit and steady. |
    Then the conversation is not pinned to the bottom
    And the page shows:
      | element             | text           |
      | button.new-messages | ↓ New messages |

  @wip
  Scenario: the new-messages button jumps back to the bottom
    Given the page has session "lido-beacon" open with "cordelia"
    And the reader is 400 px from the bottom of the conversation
    And the page has received the stream event:
      | type  | session     | text            |
      | reply | lido-beacon | Lit and steady. |
    When the page applies the action [:transcript/jump-to-bottom]
    Then the conversation is pinned to the bottom
    And the page shows no "button.new-messages" element

  @wip
  Scenario: sending a message jumps to it even when scrolled up
    Given the page has session "lido-beacon" open with "cordelia"
    And the reader is 400 px from the bottom of the conversation
    And the composer holds the draft "Is the beacon lit?"
    When the page applies the action [:message/send]
    Then the conversation is pinned to the bottom

  @wip
  Scenario: opening a session starts at its newest message
    Given the page has session "lido-beacon" open with "cordelia"
    And the reader is 400 px from the bottom of the conversation
    When the page applies the action [:session/open "lido-harbor"]
    Then the conversation is pinned to the bottom
