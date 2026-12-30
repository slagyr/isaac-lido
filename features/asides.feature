Feature: Reopening a session shows what the crew said between steps
  What a crew writes before it uses a tool shows live as it works. It is still
  there, in its place, when the session is opened again (isaac-ihh2).

  @wip
  Scenario: text written before a tool call comes back in order
    Given an Isaac root at "target/test-state"
    And config:
      | defaults.frequencies.crew | cordelia |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |
    And the crew "cordelia" allows tools: "exec/run"
    And the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the following model responses are queued:
      | type | content            | tool_call | arguments              | model |
      | text | The lens is clean. | exec__run | {"command": "echo hi"} | echo  |
      | text | All is well.       |           |                        | echo  |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Check the beacon"}
      """
    Then within 5 seconds session "lido-beacon" has transcript matching:
      | type    | message.role | message.content |
      | message | assistant    | All is well.    |
    When the client sends GET "/lido/api/sessions/lido-beacon"
    Then the response JSON contains:
      | path            | expected             |
      | messages.0.text | "Check the beacon"   |
      | messages.1.text | "The lens is clean." |
      | messages.2.tool | "exec__run"          |
      | messages.3.text | "All is well."       |
