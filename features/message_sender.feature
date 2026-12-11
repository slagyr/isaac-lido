Feature: Lido shows who sent each message
  A session can be shared by several people, and by people on other
  comms. Each message a person sends is stored with its sender, so when a
  session is opened Lido names the sender of every such message: the
  sender's name when one is known, otherwise the id they signed in as.
  Page scenarios render Lido's views directly (the same .cljc the browser
  runs).

  Tracked by isaac-5gc9.

  Background:
    Given an Isaac root at "target/test-state"
    And config:
      | http.host                 | 0.0.0.0  |
      | defaults.frequencies.crew | cordelia |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |
    And principal "phone" is configured with secret "phone-secret" and scopes "lido"

  @wip
  Scenario: an opened session says who sent each message
    Given the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the following model responses are queued:
      | type | content         | model |
      | text | Lit and steady. | echo  |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with header "Authorization: Bearer phone-secret" and body:
      """
      {"text": "Is the beacon lit?"}
      """
    Then the response status is 202
    And the Lido event stream delivers:
      | type     | session     |
      | turn-end | lido-beacon |
    When the client sends GET "/lido/api/sessions/lido-beacon" with header "Authorization: Bearer phone-secret"
    Then the response status is 200
    And the response JSON contains:
      | path              | expected             |
      | messages.0.role   | "user"               |
      | messages.0.text   | "Is the beacon lit?" |
      | messages.0.sender | "phone"              |

  @wip
  Scenario: the page shows the sender above a message
    Given the page has session "lido-beacon" open with "cordelia"
    And the page holds the messages:
      | role      | text               | sender       |
      | user      | Is the beacon lit? | Ada Lovelace |
      | assistant | Lit and steady.    |              |
    When the page renders the conversation
    Then the page shows:
      | element             | text         |
      | span.message-sender | Ada Lovelace |
