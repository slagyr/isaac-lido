Feature: Scrolling up is the reader's word
  The conversation follows new messages only while the reader is at the very
  bottom (within 4 px). Any scroll up, however small, stops the following
  and offers the way back down; only reaching the bottom again, or the
  "New messages" button, resumes it (isaac-ag7q, replacing the 80 px zone of
  isaac-sefp). These scenarios drive Lido's page actions and views directly;
  the browser specs cover real wheel, touch and key input.

  @wip
  Scenario: a small scroll up stops the following
    Given the page has session "lido-beacon" open with "cordelia"
    And the reader is 0 px from the bottom of the conversation
    When the page applies the action [:transcript/scrolled-up]
    And the page receives the stream event:
      | type  | session     | text            |
      | reply | lido-beacon | Lit and steady. |
    Then the conversation is not pinned to the bottom
    And the page shows:
      | element             | text           |
      | button.new-messages | ↓ New messages |

  @wip
  Scenario: 60 px up is no longer the bottom
    Given the page has session "lido-beacon" open with "cordelia"
    And the reader is 60 px from the bottom of the conversation
    When the page receives the stream event:
      | type  | session     | text            |
      | reply | lido-beacon | Lit and steady. |
    Then the conversation is not pinned to the bottom

  @wip
  Scenario: scrolling back to the very bottom resumes the following
    Given the page has session "lido-beacon" open with "cordelia"
    And the reader is 400 px from the bottom of the conversation
    And the reader is 0 px from the bottom of the conversation
    When the page receives the stream event:
      | type  | session     | text            |
      | reply | lido-beacon | Lit and steady. |
    Then the conversation is pinned to the bottom
    And the page shows no "button.new-messages" element
