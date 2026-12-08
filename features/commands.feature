Feature: Slash commands in Lido
  A message starting with / is a slash command: the agent answers it (/status,
  /model, /crew, /effort, /cwd, prompt templates, module commands) instead of
  a model. Lido lists a session's commands, offers them in a menu as the
  reader types / at the start of the composer, and shows a command's answer
  as a command result, not as the crew talking. Page scenarios render Lido's
  views directly (the same .cljc the browser runs).

  Background:
    Given an Isaac root at "target/test-state"
    And config:
      | defaults.frequencies.crew | cordelia |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |

  @wip
  Scenario: a session lists its slash commands with their descriptions
    Given the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the Isaac server is started
    When the client sends GET "/lido/api/sessions/lido-beacon/commands"
    Then the response status is 200
    And the response JSON contains:
      | path                   | expected              |
      | commands.0.name        | "crew"                |
      | commands.4.name        | "status"              |
      | commands.4.description | "Show session status" |

  @wip
  Scenario: a command's answer streams as a command result
    Given the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "/status"}
      """
    Then the response status is 202
    And the Lido event stream delivers:
      | type     | session     | command |
      | command  | lido-beacon | status  |
      | turn-end | lido-beacon |         |

  @wip
  Scenario: typing / offers the session's commands that match
    Given the page has session "lido-beacon" open with "cordelia"
    And the page applies the action [:commands/loaded] with:
      """
      {:commands [{:name "crew" :description "Show or switch crew"}
                  {:name "status" :description "Show session status"}]}
      """
    And the composer holds the draft "/st"
    When the page renders the composer
    Then the page shows:
      | element                  | text                |
      | span.command-name        | /status             |
      | span.command-description | Show session status |

  @wip
  Scenario: a command result shows as a result, not as the crew
    Given the page has session "lido-beacon" open with "cordelia"
    And the page holds the messages:
      | role | text    |
      | user | /status |
    When the page receives the stream event:
      | type    | session     | command | text           |
      | command | lido-beacon | status  | Crew: cordelia |
    Then the page shows:
      | element             | text           |
      | span.command-label  | /status        |
      | pre.command-output  | Crew: cordelia |
