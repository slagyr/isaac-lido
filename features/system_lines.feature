Feature: A prompt that did not come from the user shows as a small system line (isaac-mqml)
  Lido never draws a transcript entry whose origin is not a person as a user
  bubble. It returns it as a "system" message: a small line styled like a tool
  entry that says what reached the session, so a reader can see a prompt hit
  the session and is being processed. The entry stays in the transcript and
  the model still sees it. Entries with no message origin are ordinary user
  messages.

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

  @wip
  Scenario: a fired timer opens as a system line, not a user message
    Given session "lido-beacon" has transcript:
      | type    | message.role | message.content   | message.origin.kind | message.origin.handle |
      | message | user         | Is the lens clean?|                     |                       |
      | message | assistant    | Polished at dusk. |                     |                       |
      | message | user         | Check the beacon. | timer               | timer-7               |
      | message | assistant    | Lit and steady.   |                     |                       |
    And the Isaac server is started
    When the client sends GET "/lido/api/sessions/lido-beacon"
    Then the response status is 200
    And the response JSON contains:
      | path            | expected                       |
      | messages.0.role | "user"                         |
      | messages.0.text | "Is the lens clean?"           |
      | messages.2.role | "system"                       |
      | messages.2.text | "Timer fired: Check the beacon." |
      | messages.3.role | "assistant"                    |
