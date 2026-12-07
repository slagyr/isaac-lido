Feature: The crew sidebar
  The sidebar lists the crew, not sessions. Crews are ordered by their most
  recent session activity on any comm (Lido, Discord, chat, cron…); a crew
  with no sessions follows, alphabetically. Opening a crew lists its
  sessions from every comm, newest first; only one crew is open at a time,
  and opening an open crew closes it. Each crew has its own "New session"
  button; the sidebar's "New session" button starts a session with the
  default crew (the reader's setting, else the host's). Search still finds
  any session on the host. Page scenarios render Lido's views directly (the
  same .cljc the browser runs).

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
    And the isaac EDN file "config/crew/bramble.edn" exists with:
      | path  | value           |
      | model | echo            |
      | soul  | You are Bramble |

  @wip
  Scenario: crews are ordered by their latest activity on any comm
    Given the following sessions exist:
      | name        | crew     | origin.kind | updated-at           |
      | lido-beacon | cordelia | lido        | 2026-12-01T10:00:00Z |
      | discord-417 | atticus  | discord     | 2026-12-03T10:00:00Z |
      | harbor      | cordelia | cli         | 2026-12-02T10:00:00Z |
    And the Isaac server is started
    When the client sends GET "/lido/api/crews"
    Then the response status is 200
    And the response JSON contains:
      | path             | expected               |
      | crews.0          | "atticus"              |
      | crews.1          | "cordelia"             |
      | crews.2          | "bramble"              |
      | updated.atticus  | "2026-12-03T10:00:00Z" |
      | updated.cordelia | "2026-12-02T10:00:00Z" |
      | default          | "cordelia"             |

  @wip
  Scenario: a crew's sessions come from every comm, newest first
    Given the following sessions exist:
      | name        | crew     | origin.kind | updated-at           |
      | lido-beacon | cordelia | lido        | 2026-12-01T10:00:00Z |
      | discord-417 | cordelia | discord     | 2026-12-03T10:00:00Z |
      | harbor      | cordelia | cli         | 2026-12-02T10:00:00Z |
      | seeds       | atticus  | cli         | 2026-12-04T10:00:00Z |
    And the Isaac server is started
    When the client sends GET "/lido/api/sessions?crew=cordelia"
    Then the response status is 200
    And the response JSON contains:
      | path            | expected      |
      | sessions.0.id   | "discord-417" |
      | sessions.1.id   | "harbor"      |
      | sessions.2.id   | "lido-beacon" |
      | sessions.0.crew | "cordelia"    |

  @wip
  Scenario: opening a crew lists its sessions under it
    Given the page applies the action [:crews/loaded] with:
      """
      {:crews ["cordelia" "atticus"] :default "cordelia"}
      """
    When the page applies the action [:crew/open "cordelia"]
    And the page applies the action [:crew-sessions/loaded] with:
      """
      {:crew "cordelia" :sessions [{:id "discord-417" :label "Is the beacon lit?" :crew "cordelia"}
                                   {:id "lido-beacon" :label "Beacon maintenance" :crew "cordelia"}]}
      """
    Then the page shows:
      | element            | text               |
      | span.crew-name     | cordelia           |
      | span.crew-name     | atticus            |
      | span.session-title | Is the beacon lit? |
      | span.session-title | Beacon maintenance |

  @wip
  Scenario: opening an open crew closes it
    Given the page applies the action [:crews/loaded] with:
      """
      {:crews ["cordelia" "atticus"] :default "cordelia"}
      """
    And the page applies the action [:crew/open "cordelia"]
    And the page applies the action [:crew-sessions/loaded] with:
      """
      {:crew "cordelia" :sessions [{:id "discord-417" :label "Is the beacon lit?" :crew "cordelia"}]}
      """
    When the page applies the action [:crew/open "cordelia"]
    Then the page shows no "span.session-title" element

  @wip
  Scenario: a crew's New session button starts a session with that crew
    Given the page applies the action [:crews/loaded] with:
      """
      {:crews ["cordelia" "atticus"] :default "cordelia"}
      """
    When the page applies the action [:session/new "atticus"]
    Then the page shows:
      | element           | text    |
      | span.session-crew | atticus |

  @wip
  Scenario: the sidebar's New session button starts a session with the default crew
    Given the page applies the action [:crews/loaded] with:
      """
      {:crews ["cordelia" "atticus"] :default "cordelia"}
      """
    When the page applies the action [:session/new]
    Then the page shows:
      | element           | text     |
      | span.session-crew | cordelia |
