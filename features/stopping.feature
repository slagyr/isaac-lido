@wip
Feature: Stopping a running turn from Lido
  A reader can stop the turn running in the session they are looking at:
  press Escape twice, or press Stop on the working line. The first Escape
  only asks; any other input takes the question back. Escape keeps its
  other jobs, so it closes whatever is open before it asks. Stopping ends
  that turn only: a message waiting behind it still gets its own turn.
  Page scenarios render Lido's views directly (the same .cljc the browser
  runs) (isaac-u7ee).

  Background:
    Given an Isaac root at "target/test-state"
    And config:
      | defaults.frequencies.crew | cordelia |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |

  Scenario: stopping a turn ends it before the crew has answered
    Given the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the following model responses are queued:
      | type | content         | model | wait |
      | text | Lit and steady. | echo  | true |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Is the beacon lit?"}
      """
    Then within 5 seconds session "lido-beacon" is waiting on the model
    When the client sends POST "/lido/api/sessions/lido-beacon/cancel" with body:
      """
      {}
      """
    Then the response status is 200
    And the response JSON contains:
      | path      | expected |
      | cancelled | true     |
    And the Lido event stream delivers:
      | type       | session     |
      | turn-start | lido-beacon |
      | turn-end   | lido-beacon |

  Scenario: a message waiting behind a stopped turn still gets its own turn
    Given the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the following model responses are queued:
      | type | content         | model | wait |
      | text | Lit and steady. | echo  | true |
      | text | High at noon.   | echo  |      |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Is the beacon lit?"}
      """
    Then within 5 seconds session "lido-beacon" is waiting on the model
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "When is the tide?"}
      """
    And the client sends POST "/lido/api/sessions/lido-beacon/cancel" with body:
      """
      {}
      """
    Then the Lido event stream delivers:
      | type       | session     | text          |
      | turn-start | lido-beacon |               |
      | turn-end   | lido-beacon |               |
      | turn-start | lido-beacon |               |
      | reply      | lido-beacon | High at noon. |

  Scenario: stopping an idle session leaves its next message alone
    Given the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the following model responses are queued:
      | type | content         | model |
      | text | Lit and steady. | echo  |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/cancel" with body:
      """
      {}
      """
    Then the response status is 200
    And the response JSON contains:
      | path      | expected |
      | cancelled | false    |
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Is the beacon lit?"}
      """
    Then the Lido event stream delivers:
      | type  | session     | text            |
      | reply | lido-beacon | Lit and steady. |

  Scenario: Escape asks, and Escape again stops the turn
    Given the page has session "lido-beacon" open with "cordelia"
    And the page has received the stream event:
      | type       | session     |
      | turn-start | lido-beacon |
    When the page applies the action [:escape/press]
    Then the page shows:
      | element          | text                                   |
      | span.status-crew | Press Escape again to cancel the turn. |
    When the page applies the action [:escape/press]
    Then the page shows:
      | element          | text      |
      | span.status-crew | Stopping… |

  Scenario: typing after the first Escape takes the question back
    Given the page has session "lido-beacon" open with "cordelia"
    And the page has received the stream event:
      | type       | session     |
      | turn-start | lido-beacon |
    And the page applies the action [:escape/press]
    When the page applies the action [:draft/set] with:
      """
      "Check the lens too"
      """
    Then the page shows:
      | element          | text                |
      | span.status-crew | Cordelia is working |
    When the page applies the action [:escape/press]
    Then the page shows:
      | element          | text                                   |
      | span.status-crew | Press Escape again to cancel the turn. |

  Scenario: Escape closes an open panel before it asks about the turn
    Given the page has session "lido-beacon" open with "cordelia"
    And the page has received the stream event:
      | type       | session     |
      | turn-start | lido-beacon |
    And the page applies the action [:settings/open]
    When the page applies the action [:escape/press]
    Then the page shows no "section.settings-sheet" element
    And the page shows:
      | element          | text                |
      | span.status-crew | Cordelia is working |

  Scenario: the working line has a Stop button that stops the turn in one press
    Given the page has session "lido-beacon" open with "cordelia"
    When the page receives the stream event:
      | type       | session     |
      | turn-start | lido-beacon |
    Then the page shows:
      | element          | text |
      | button.stop-turn | Stop |
    When the page applies the action [:turn/stop]
    Then the page shows:
      | element          | text      |
      | span.status-crew | Stopping… |
