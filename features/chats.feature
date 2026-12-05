Feature: Lido's chats
  A Lido chat is an Isaac session tagged `:lido`. Lido keeps each chat's
  title in its own record, lists only its own chats, and opens only its own
  chats' transcripts, so the page can never be used to read another comm's
  sessions. Sending messages comes in a later slice (isaac-9m36).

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
  Scenario: a new chat keeps its title and shows in the chat list
    Given the Isaac server is started
    When the client sends POST "/lido/api/chats" with body:
      """
      {"title": "Beacon maintenance", "crew": "atticus"}
      """
    Then the response status is 201
    When the client sends GET "/lido/api/chats"
    Then the response status is 200
    And the response JSON contains:
      | path          | expected             |
      | chats.0.title | "Beacon maintenance" |
      | chats.0.crew  | "atticus"            |

  @wip
  Scenario: a new chat must name a crew this host has
    Given the Isaac server is started
    When the client sends POST "/lido/api/chats" with body:
      """
      {"title": "Lost at sea", "crew": "nobody"}
      """
    Then the response status is 400
    And the response JSON contains:
      | path  | expected                |
      | error | "unknown crew: nobody" |

  @wip
  Scenario: the chat list holds only Lido chats, newest first
    Given the following sessions exist:
      | name        | crew     | tags     | updated-at           |
      | lido-older  | cordelia | #{:lido} | 2026-12-01T10:00:00Z |
      | lido-newer  | atticus  | #{:lido} | 2026-12-03T10:00:00Z |
      | discord-417 | cordelia | #{}      | 2026-12-04T10:00:00Z |
    And the Isaac server is started
    When the client sends GET "/lido/api/chats"
    Then the response status is 200
    And the response JSON contains:
      | path          | expected     |
      | chats.0.id    | "lido-newer" |
      | chats.0.title | "lido-newer" |
      | chats.0.crew  | "atticus"    |
      | chats.1.id    | "lido-older" |

  @wip
  Scenario: opening a chat returns its conversation
    Given the following sessions exist:
      | name        | crew     | tags     |
      | lido-beacon | cordelia | #{:lido} |
    And session "lido-beacon" has transcript:
      | type    | message.role | message.content    |
      | message | user         | Is the beacon lit? |
      | message | assistant    | Lit and steady.    |
    And the Isaac server is started
    When the client sends GET "/lido/api/chats/lido-beacon"
    Then the response status is 200
    And the response JSON contains:
      | path            | expected             |
      | crew            | "cordelia"           |
      | messages.0.role | "user"               |
      | messages.0.text | "Is the beacon lit?" |
      | messages.1.role | "assistant"          |
      | messages.1.text | "Lit and steady."    |

  @wip
  Scenario: Lido will not open a session that is not a Lido chat
    Given the following sessions exist:
      | name        | crew     |
      | discord-417 | cordelia |
    And the Isaac server is started
    When the client sends GET "/lido/api/chats/discord-417"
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
