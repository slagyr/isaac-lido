Feature: A page that opens mid-turn knows the crew is working
  Opening a session says whether a turn is running in it, so a page loaded
  or refreshed while the crew works shows the working indicator instead of
  looking idle (isaac-ikim).

  Background:
    Given an Isaac root at "target/test-state"
    And config:
      | defaults.frequencies.crew | cordelia |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |

  Scenario: a session with a turn running opens busy
    Given the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the following model responses are queued:
      | type | content         | model |
      | text | Lit and steady. | echo  |
    And grover holds its next reply for 1500 ms
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Is the beacon lit?"}
      """
    Then the response status is 202
    When the client sends GET "/lido/api/sessions/lido-beacon"
    Then the response JSON contains:
      | path | expected |
      | busy | true     |

  @wip
  Scenario: a session whose turn has just ended opens not busy
    Given the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the following model responses are queued:
      | type | content         | model |
      | text | Lit and steady. | echo  |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Is the beacon lit?"}
      """
    Then the Lido event stream delivers:
      | type     | session     |
      | turn-end | lido-beacon |
    When the client sends GET "/lido/api/sessions/lido-beacon"
    Then the response JSON contains:
      | path | expected |
      | busy | false    |

  Scenario: an idle session opens not busy
    Given the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the Isaac server is started
    When the client sends GET "/lido/api/sessions/lido-beacon"
    Then the response JSON contains:
      | path | expected |
      | busy | false    |

  Scenario: a page that opens a busy session shows the crew working
    When the page applies the action [:session/loaded] with:
      """
      {:crew "cordelia" :messages [] :busy true}
      """
    Then the page shows:
      | element          | text                |
      | span.status-crew | Cordelia is working |
