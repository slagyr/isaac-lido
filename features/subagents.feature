Feature: Sub-agents under the composer
  When a crew spawns sub-agents during a turn, each shows under the
  composer as a little bot labeled with its task: spinning while it works,
  dimmed with a check (or a cross) once it has finished. Finished ones stay
  until the next turn starts; one still at work stays until it finishes.
  The sidebar lists every running sub-agent, whichever session spawned it. Clicking one opens its session in a pane beside the
  conversation that spawned it. Sub-agent sessions stay out of the crew
  lists and search; this row is how the reader reaches them. A sub-agent's
  label is its session's title, else the first line of its task. Page
  scenarios render Lido's views directly (the same .cljc the browser runs).

  Scenario: an opened session lists the sub-agents it spawned
    Given an Isaac root at "target/test-state"
    And the following sessions exist:
      | name        | crew     | origin.kind | parent      | title                 |
      | lido-beacon | cordelia | lido        |             |                       |
      | scout-7     | cordelia | subagent    | lido-beacon | Fetch the tide tables |
    And the Isaac server is started
    When the client sends GET "/lido/api/sessions/lido-beacon"
    Then the response status is 200
    And the response JSON contains:
      | path              | expected                |
      | subagents.0.id    | "scout-7"               |
      | subagents.0.label | "Fetch the tide tables" |

  Scenario: a sub-agent at work shows under the composer, then shows it has finished
    Given the page has session "lido-beacon" open with "cordelia"
    When the page receives the stream event:
      | type     | session     | subagent | label                 | status  |
      | subagent | lido-beacon | scout-7  | Fetch the tide tables | running |
    Then the page shows:
      | element             | text                  |
      | span.subagent-label | Fetch the tide tables |
      | span.subagent-spin  |                       |
    When the page receives the stream event:
      | type     | session     | subagent | label                 | status |
      | subagent | lido-beacon | scout-7  | Fetch the tide tables | done   |
    Then the page shows:
      | element             | text |
      | span.subagent-badge | ✓    |

  Scenario: the sidebar shows a sub-agent at work for a session that isn't open
    Given the page has session "lido-beacon" open with "cordelia"
    When the page receives the stream event:
      | type     | session     | subagent | label                 | status  | parent-label |
      | subagent | lido-harbor | scout-7  | Fetch the tide tables | running | Harbor watch |
    Then the page shows:
      | element            | text                  |
      | span.session-title | Fetch the tide tables |

  Scenario: clicking a sub-agent opens its session beside the conversation
    Given the page lists the sessions:
      | id          | label              | crew     |
      | lido-beacon | Beacon maintenance | cordelia |
    And the page applies the action [:session/open "lido-beacon"]
    And the page has received the stream event:
      | type     | session     | subagent | label                 | status  |
      | subagent | lido-beacon | scout-7  | Fetch the tide tables | running |
    When the page applies the action [:subagent/open "scout-7"]
    Then the page shows:
      | element         | text                  |
      | span.pane-title | Beacon maintenance    |
      | span.pane-title | Fetch the tide tables |
