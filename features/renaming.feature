Feature: Renaming a session
  The reader names a session by clicking its title in the top bar. Until
  then its label is its first message; nothing names it automatically. The
  name is the session's own `:title`, so it shows in `isaac sessions list`
  and on every comm. An empty name clears the title, and the label falls
  back to the first message.

  Background:
    Given an Isaac root at "target/test-state"
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |
    And the following sessions exist:
      | name        | crew     | origin.kind |
      | lido-beacon | cordelia | lido        |
    And session "lido-beacon" has transcript:
      | type    | message.role | message.content |
      | message | user         | hello           |
      | message | assistant    | Hello there.    |

  @wip
  Scenario: renaming a session sets its title
    Given the Isaac server is started
    When the client sends POST "/lido/api/sessions/lido-beacon/title" with body:
      """
      {"title": "Beacon maintenance"}
      """
    Then the response status is 200
    When the client sends GET "/lido/api/sessions"
    Then the response JSON contains:
      | path             | expected             |
      | sessions.0.title | "Beacon maintenance" |
      | sessions.0.label | "Beacon maintenance" |

  @wip
  Scenario: an empty name clears the title
    Given the Isaac server is started
    When the client sends POST "/lido/api/sessions/lido-beacon/title" with body:
      """
      {"title": "Beacon maintenance"}
      """
    And the client sends POST "/lido/api/sessions/lido-beacon/title" with body:
      """
      {"title": ""}
      """
    Then the response status is 200
    When the client sends GET "/lido/api/sessions"
    Then the response JSON contains:
      | path             | expected |
      | sessions.0.label | "hello"  |
