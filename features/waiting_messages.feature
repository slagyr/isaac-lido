Feature: Messages waiting behind a running turn
  A message sent with Enter while the crew works waits for the turn to end,
  then gets a turn of its own. Ctrl-Enter sends it into the running turn
  instead, and everything already waiting goes with it, in order: the crew
  reads it all after the step it is on. Send now, beside the first one
  waiting, does the same without a keyboard. Stopping the turn makes the
  first one next; that is in stopping.feature (isaac-mt10, isaac-thc5).

  Scenario: a message sent while the crew works waits for the crew to finish
    Given the page has session "lido-beacon" open with "cordelia"
    And the page has received the stream event:
      | type       | session     |
      | turn-start | lido-beacon |
    And the composer holds the draft "Check the lens too"
    When the page applies the action [:message/send]
    Then the page shows:
      | element           | text                           |
      | span.queued-label | Waiting for Cordelia to finish |
      | span.queued-text  | Check the lens too             |
      | button.send-now   | Send now                       |

  Scenario: Send now gives the waiting message to the running turn
    Given the page has session "lido-beacon" open with "cordelia"
    And the page has received the stream event:
      | type       | session     |
      | turn-start | lido-beacon |
    And the composer holds the draft "Check the lens too"
    And the page applies the action [:message/send]
    When the page applies the action [:queue/join "lido-beacon"]
    Then the page shows:
      | element           | text                                           |
      | span.queued-label | Cordelia will read this after the current step |
      | span.status-crew  | Cordelia is working                            |

  Scenario: stopping the turn makes the waiting message next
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

  Scenario: a waiting message gets its own turn when the running one ends
    Given an Isaac root at "target/test-state"
    And config:
      | defaults.frequencies.crew | cordelia |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |
    And the following sessions exist:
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
    Then the log has entries matching:
      | event         | session     |
      | :turn/waiting | lido-beacon |
    When the model releases session "lido-beacon"
    Then within 5 seconds session "lido-beacon" has transcript matching:
      | type    | message.role | message.content    |
      | message | user         | Is the beacon lit? |
      | message | assistant    | Lit and steady.    |
      | message | user         | When is the tide?  |
      | message | assistant    | High at noon.      |
    And the log has no entries matching:
      | event          | session     |
      | :turn/absorbed | lido-beacon |

  Scenario: Ctrl-Enter sends everything waiting into the running turn, in order
    Given an Isaac root at "target/test-state"
    And config:
      | defaults.frequencies.crew | cordelia |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |
    And the following sessions exist:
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
    Then the log has entries matching:
      | event         | session     |
      | :turn/waiting | lido-beacon |
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "And the wind?", "join": true}
      """
    Then the log has entries matching:
      | event         | session     |
      | :turn/joining | lido-beacon |
      | :turn/waiting | lido-beacon |
    When the model releases session "lido-beacon"
    Then the log has entries matching:
      | event          | session     | count |
      | :turn/absorbed | lido-beacon | 2     |
    And within 5 seconds session "lido-beacon" has transcript matching:
      | type    | message.role | message.content    |
      | message | user         | Is the beacon lit? |
      | message | assistant    | Lit and steady.    |
      | message | user         | When is the tide?  |
      | message | user         | And the wind?      |
      | message | assistant    | High at noon.      |

  Scenario: Send now sends what waits without a new message
    Given an Isaac root at "target/test-state"
    And config:
      | defaults.frequencies.crew | cordelia |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |
    And the following sessions exist:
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
    Then the log has entries matching:
      | event         | session     |
      | :turn/waiting | lido-beacon |
    When the client sends POST "/lido/api/sessions/lido-beacon/join" with body:
      """
      {}
      """
    Then the response status is 200
    And the response JSON contains:
      | path   | expected |
      | joined | 1        |
    When the model releases session "lido-beacon"
    Then the log has entries matching:
      | event          | session     | count |
      | :turn/absorbed | lido-beacon | 1     |
