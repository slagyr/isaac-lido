Feature: Messages waiting behind a running turn
  A message sent while the crew works is on its way: the crew reads it after
  the step it is on. The page says so beside the message. Send now, on the
  first one waiting, stops the running turn, so the message is read at once.
  That a stopped turn hands over to the message behind it is in
  stopping.feature (isaac-mt10).

  @wip
  Scenario: a message sent while the crew works says when it will be read
    Given the page has session "lido-beacon" open with "cordelia"
    And the page has received the stream event:
      | type       | session     |
      | turn-start | lido-beacon |
    And the composer holds the draft "Check the lens too"
    When the page applies the action [:message/send]
    Then the page shows:
      | element           | text                                           |
      | span.queued-label | Cordelia will read this after the current step |
      | span.queued-text  | Check the lens too                             |
      | button.send-now   | Send now                                       |

  @wip
  Scenario: Send now stops the turn, so the message is next
    Given the page has session "lido-beacon" open with "cordelia"
    And the page has received the stream event:
      | type       | session     |
      | turn-start | lido-beacon |
    And the composer holds the draft "Check the lens too"
    And the page applies the action [:message/send]
    When the page applies the action [:turn/stop "lido-beacon"]
    Then the page shows:
      | element           | text                         |
      | span.status-crew  | Stopping…                    |
      | span.queued-label | Cordelia will read this next |
