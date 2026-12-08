Feature: Lido's sessions
  Lido's list holds Lido's own sessions: the ones started in Lido and the
  ones opened in Lido, newest first. Every other session on the host is a
  search away: search matches a session's title, id or crew. A new session
  needs no title; until it has one, its label is its first message. A
  session's title is the session's own `:title`, so a title set in Lido
  shows in `isaac sessions list` and the other way round. A session Lido
  starts records origin `{:kind :lido}`.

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

  Scenario: a new session needs no title and takes the default crew
    Given the Isaac server is started
    When the client sends POST "/lido/api/sessions" with body:
      """
      {}
      """
    Then the response status is 201
    When the client sends GET "/lido/api/sessions"
    Then the response status is 200
    And the response JSON contains:
      | path             | expected      |
      | sessions.0.crew  | "cordelia"    |
      | sessions.0.label | "New session" |

  Scenario: a session's label is its title, or its first message until it has one
    Given the following sessions exist:
      | name         | crew     | origin.kind | updated-at           |
      | lido-harbor  | atticus  | lido        | 2026-12-01T10:00:00Z |
      | lido-beacon  | cordelia | lido        | 2026-12-02T10:00:00Z |
    And session "lido-beacon" has transcript:
      | type    | message.role | message.content    |
      | message | user         | Is the beacon lit? |
      | message | assistant    | Lit and steady.    |
    And the Isaac server is started
    When the client sends GET "/lido/api/sessions"
    Then the response status is 200
    And the response JSON contains:
      | path             | expected             |
      | sessions.0.id    | "lido-beacon"        |
      | sessions.0.label | "Is the beacon lit?" |
      | sessions.1.id    | "lido-harbor"        |
      | sessions.1.label | "New session"        |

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

  Scenario: the session list holds the sessions Lido started, newest first
    Given the following sessions exist:
      | name        | crew     | origin.kind | updated-at           |
      | lido-older  | cordelia | lido        | 2026-12-01T10:00:00Z |
      | lido-beacon | atticus  | lido        | 2026-12-02T10:00:00Z |
      | harbor      | atticus  | cli         | 2026-12-03T10:00:00Z |
      | discord-417 | cordelia | discord     | 2026-12-04T10:00:00Z |
    And the Isaac server is started
    When the client sends GET "/lido/api/sessions"
    Then the response status is 200
    And the response JSON contains:
      | path            | expected      |
      | sessions.0.id   | "lido-beacon" |
      | sessions.0.crew | "atticus"     |
      | sessions.1.id   | "lido-older"  |

  Scenario: search finds any session on the host by title, id or crew
    Given the following sessions exist:
      | name        | crew     | origin.kind | updated-at           |
      | harbor      | atticus  | cli         | 2026-12-01T10:00:00Z |
      | discord-417 | cordelia | discord     | 2026-12-02T10:00:00Z |
      | lido-beacon | cordelia | lido        | 2026-12-03T10:00:00Z |
    And the Isaac server is started
    When the client sends POST "/lido/api/sessions" with body:
      """
      {"title": "Lighthouse rota", "crew": "cordelia"}
      """
    Then the response status is 201
    When the client sends GET "/lido/api/sessions?q=HARBOR"
    Then the response status is 200
    And the response JSON contains:
      | path            | expected  |
      | sessions.0.id   | "harbor"  |
      | sessions.0.crew | "atticus" |
    When the client sends GET "/lido/api/sessions?q=atticus"
    Then the response JSON contains:
      | path          | expected |
      | sessions.0.id | "harbor" |
    When the client sends GET "/lido/api/sessions?q=discord"
    Then the response JSON contains:
      | path          | expected      |
      | sessions.0.id | "discord-417" |
    When the client sends GET "/lido/api/sessions?q=rota"
    Then the response JSON contains:
      | path             | expected          |
      | sessions.0.title | "Lighthouse rota" |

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

  Scenario: a session opened in Lido stays in Lido's list
    Given the following sessions exist:
      | name        | crew     | origin.kind | updated-at           |
      | lido-beacon | cordelia | lido        | 2026-12-01T10:00:00Z |
      | harbor      | atticus  | cli         | 2026-12-02T10:00:00Z |
      | discord-417 | cordelia | discord     | 2026-12-03T10:00:00Z |
    And the Isaac server is started
    When the client sends GET "/lido/api/sessions/harbor"
    Then the response status is 200
    When the client sends GET "/lido/api/sessions"
    Then the response status is 200
    And the response JSON contains:
      | path          | expected      |
      | sessions.0.id | "harbor"      |
      | sessions.1.id | "lido-beacon" |

  Scenario: opening a session that does not exist answers 404
    Given the Isaac server is started
    When the client sends GET "/lido/api/sessions/nowhere-9"
    Then the response status is 404

  Scenario: the crew picker lists this host's crews and marks the default
    Given the Isaac server is started
    When the client sends GET "/lido/api/crews"
    Then the response status is 200
    And the response JSON contains:
      | path    | expected   |
      | crews.0 | "cordelia" |
      | crews.1 | "atticus"  |
      | default | "cordelia" |

  Scenario: reopening a session shows the acks saved with it
    Given the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And session "lido-beacon" has transcript:
      | type    | message.role | message.content                     | text                             |
      | message | user         | Check the beacon logs               |                                  |
      | ack     |              |                                     | On it, checking the beacon logs. |
      | message | assistant    | The beacon has been lit since dusk. |                                  |
    And the Isaac server is started
    When the client sends GET "/lido/api/sessions/lido-beacon"
    Then the response status is 200
    And the response JSON contains:
      | path            | expected                              |
      | messages.0.role | "user"                                |
      | messages.1.role | "ack"                                 |
      | messages.1.text | "On it, checking the beacon logs."    |
      | messages.2.role | "assistant"                           |
      | messages.2.text | "The beacon has been lit since dusk." |

  Scenario: session times are UTC, even when stored without a zone
    Given the following sessions exist:
      | name        | crew     | origin.kind | updated-at          |
      | lido-beacon | cordelia | lido        | 2026-12-01T10:00:00 |
    And the Isaac server is started
    When the client sends GET "/lido/api/sessions?crew=cordelia"
    Then the response status is 200
    And the response JSON contains:
      | path               | expected               |
      | sessions.0.updated | "2026-12-01T10:00:00Z" |
    When the client sends GET "/lido/api/crews"
    Then the response JSON contains:
      | path             | expected               |
      | updated.cordelia | "2026-12-01T10:00:00Z" |

  @wip
  Scenario: a session whose first message has no readable text is named after its comm
    Given the following sessions exist:
      | name            | crew     | origin.kind |
      | imessage-harbor | cordelia | imessage    |
    And session "imessage-harbor" has transcript:
      | type    | message.role | message.content |
      | message | user         | ￼          |
    And the Isaac server is started
    When the client sends GET "/lido/api/sessions?crew=cordelia"
    Then the response JSON contains:
      | path             | expected           |
      | sessions.0.label | "iMessage session" |
