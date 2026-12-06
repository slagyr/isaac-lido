Feature: Opening a long session shows its latest messages first
  Opening a session returns only its latest messages (50 unless the client
  asks for fewer) and "before", the position where older messages begin, or
  null at the start of the session. Asking with ?before= returns the page
  just above it, so the page can load history as the reader scrolls up.

  Background:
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
    And session "lido-beacon" has transcript:
      | type    | message.role | message.content     |
      | message | user         | Light the beacon.   |
      | message | assistant    | Lit.                |
      | message | user         | Is the lens clean?  |
      | message | assistant    | Polished at dusk.   |
      | message | user         | Who keeps the rota? |
    And the Isaac server is started

  @wip
  Scenario: opening a session returns its latest messages and where older ones begin
    When the client sends GET "/lido/api/sessions/lido-beacon?limit=2"
    Then the response status is 200
    And the response JSON contains:
      | path            | expected              |
      | messages.0.text | "Polished at dusk."   |
      | messages.1.text | "Who keeps the rota?" |
      | before          | 3                     |

  @wip
  Scenario: asking before a position returns the page above it, back to the start
    When the client sends GET "/lido/api/sessions/lido-beacon?before=3&limit=2"
    Then the response status is 200
    And the response JSON contains:
      | path            | expected             |
      | messages.0.text | "Lit."               |
      | messages.1.text | "Is the lens clean?" |
      | before          | 1                    |
    When the client sends GET "/lido/api/sessions/lido-beacon?before=1&limit=2"
    Then the response status is 200
    And the response JSON contains:
      | path            | expected            |
      | messages.0.text | "Light the beacon." |
      | before          | null                |
