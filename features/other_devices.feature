Feature: A message shows on every device that has the session open
  A message sent from one page reaches every other page that has the
  session open, as soon as it is sent. A message that waits behind a
  running turn waits on all of them, and says there too whether it waits
  for the crew to finish or for the current step. Each page names itself
  when it sends, so the one that sent a message doesn't show it twice
  (isaac-7a3w).

  @wip
  Scenario: a sent message goes out to every open page before the turn starts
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
      | type | content         | model |
      | text | Lit and steady. | echo  |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Is the beacon lit?", "page": "deck-tablet"}
      """
    Then the Lido event stream delivers:
      | type       | session     | text               | page        |
      | sent       | lido-beacon | Is the beacon lit? | deck-tablet |
      | turn-start | lido-beacon |                    |             |
      | reply      | lido-beacon | Lit and steady.    |             |

  @wip
  Scenario: a message sent mid-turn goes out as waiting, and Send now goes out too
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
      {"text": "Is the beacon lit?", "page": "deck-tablet"}
      """
    Then within 5 seconds session "lido-beacon" is waiting on the model
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "When is the tide?", "page": "deck-tablet"}
      """
    Then the log has entries matching:
      | event         | session     |
      | :turn/waiting | lido-beacon |
    When the client sends POST "/lido/api/sessions/lido-beacon/join" with body:
      """
      {}
      """
    And the model releases session "lido-beacon"
    Then the Lido event stream delivers:
      | type    | session     | text              | waits-for |
      | sent    | lido-beacon | When is the tide? | turn      |
      | joining | lido-beacon |                   |           |
      | joined  | lido-beacon | When is the tide? |           |

  @wip
  Scenario: a message sent from another device shows, with the crew at work
    Given the page has session "lido-beacon" open with "cordelia"
    When the page receives the stream event:
      | type | session     | text               | page        |
      | sent | lido-beacon | Is the beacon lit? | deck-tablet |
    Then the page shows:
      | element          | text                |
      | div.message.user | Is the beacon lit?  |
      | span.status-crew | Cordelia is working |

  @wip
  Scenario: a message waiting on another device waits here too
    Given the page has session "lido-beacon" open with "cordelia"
    And the page has received the stream event:
      | type       | session     |
      | turn-start | lido-beacon |
    When the page receives the stream event:
      | type | session     | text              | page        | waits-for |
      | sent | lido-beacon | When is the tide? | deck-tablet | turn      |
    Then the page shows:
      | element           | text                           |
      | span.queued-label | Waiting for Cordelia to finish |
      | span.queued-text  | When is the tide?              |
      | button.send-now   | Send now                       |

  @wip
  Scenario: Send now on another device shows here
    Given the page has session "lido-beacon" open with "cordelia"
    And the page has received the stream event:
      | type       | session     |
      | turn-start | lido-beacon |
    And the page has received the stream event:
      | type | session     | text              | page        | waits-for |
      | sent | lido-beacon | When is the tide? | deck-tablet | turn      |
    When the page receives the stream event:
      | type    | session     |
      | joining | lido-beacon |
    Then the page shows:
      | element           | text                                           |
      | span.queued-label | Cordelia will read this after the current step |
      | span.queued-text  | When is the tide?                              |
