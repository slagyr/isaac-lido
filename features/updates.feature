@wip
Feature: An open page says when Lido was updated
  A page keeps the code it loaded until it is refreshed, even after the
  server is updated. The server names the version of its page each time a
  page connects to the event stream, and a page that was loaded with another
  version says so and offers a refresh. It never refreshes by itself. What
  the reader was typing is still there after the refresh (isaac-nre6).

  Scenario: a page learns the server's version when it connects
    Given an Isaac root at "target/test-state"
    And the Isaac server is started
    When the client opens the Lido event stream
    Then the Lido event stream delivers:
      | type    |
      | version |

  Scenario: an open page offers a refresh after Lido is updated
    Given the page has session "lido-beacon" open with "cordelia"
    And the page has received the stream event:
      | type    | version |
      | version | spring  |
    When the page receives the stream event:
      | type    | version |
      | version | summer  |
    Then the page shows:
      | element               | text              |
      | span.update-text      | Lido was updated. |
      | button.update-refresh | Refresh           |

  Scenario: a restart without an update says nothing
    Given the page has session "lido-beacon" open with "cordelia"
    And the page has received the stream event:
      | type    | version |
      | version | spring  |
    When the page receives the stream event:
      | type    | version |
      | version | spring  |
    Then the page shows no div.update-notice element
