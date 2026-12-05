Feature: Lido's sessions
  Lido shows Isaac sessions: every session on the host, whichever comm
  opened it. A session's title is the session's own `:title`, so a title set
  in Lido shows in `isaac sessions list` and the other way round. A session
  Lido opens records origin `{:kind :lido}`. Sending messages comes in a
  later slice (isaac-hl3e).

  Background:
    Given an Isaac root at "target/test-state"
    And config:
      | defaults.frequencies.crew | cordelia |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |
    And the isaac EDN file "config/crew/atticus.edn" exists with:
      | path  | value           |
      | model | echo            |
      | soul  | You are Atticus |

  @wip
  Scenario: a new session keeps its title and shows in the session list
    Given the Isaac server is started
    When the client sends POST "/lido/api/sessions" with body:
      """
      {"title": "Beacon maintenance", "crew": "atticus"}
      """
    Then the response status is 201
    When the client sends GET "/lido/api/sessions"
    Then the response status is 200
    And the response JSON contains:
      | path             | expected             |
      | sessions.0.title | "Beacon maintenance" |
      | sessions.0.crew  | "atticus"            |

  @wip
  Scenario: a new session must name a crew this host has
    Given the Isaac server is started
    When the client sends POST "/lido/api/sessions" with body:
      """
      {"title": "Lost at sea", "crew": "nobody"}
      """
    Then the response status is 400
    And the response JSON contains:
      | path  | expected               |
      | error | "unknown crew: nobody" |

  @wip
  Scenario: the session list holds every session on the host, newest first
    Given the following sessions exist:
      | name        | crew     | updated-at           |
      | lido-older  | cordelia | 2026-12-01T10:00:00Z |
      | harbor      | atticus  | 2026-12-02T10:00:00Z |
      | discord-417 | cordelia | 2026-12-04T10:00:00Z |
    And the Isaac server is started
    When the client sends GET "/lido/api/sessions"
    Then the response status is 200
    And the response JSON contains:
      | path            | expected      |
      | sessions.0.id   | "discord-417" |
      | sessions.1.id   | "harbor"      |
      | sessions.1.crew | "atticus"     |
      | sessions.2.id   | "lido-older"  |

  @wip
  Scenario: opening a session another comm started returns its conversation
    Given the following sessions exist:
      | name        | crew     |
      | discord-417 | cordelia |
    And session "discord-417" has transcript:
      | type    | message.role | message.content    |
      | message | user         | Is the beacon lit? |
      | message | assistant    | Lit and steady.    |
    And the Isaac server is started
    When the client sends GET "/lido/api/sessions/discord-417"
    Then the response status is 200
    And the response JSON contains:
      | path            | expected             |
      | id              | "discord-417"        |
      | crew            | "cordelia"           |
      | messages.0.role | "user"               |
      | messages.0.text | "Is the beacon lit?" |
      | messages.1.role | "assistant"          |
      | messages.1.text | "Lit and steady."    |

  @wip
  Scenario: opening a session that does not exist answers 404
    Given the Isaac server is started
    When the client sends GET "/lido/api/sessions/nowhere-9"
    Then the response status is 404

  @wip
  Scenario: the crew picker lists this host's crews and marks the default
    Given the Isaac server is started
    When the client sends GET "/lido/api/crews"
    Then the response status is 200
    And the response JSON contains:
      | path    | expected   |
      | crews.0 | "atticus"  |
      | crews.1 | "cordelia" |
      | default | "cordelia" |
