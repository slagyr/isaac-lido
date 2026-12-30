Feature: What a crew says mid-turn reads as a message
  comm__say lets a crew tell the person something before its turn ends. On the
  page it is an ordinary message from the crew, both as it happens and when
  the session is opened again; it is never folded in with the tools
  (isaac-nczk).

  @wip
  Scenario: said words show as the crew's message, live and on reopening
    Given an Isaac root at "target/test-state"
    And config:
      | defaults.frequencies.crew | cordelia |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |
    And the crew "cordelia" allows tools: "comm/say,exec/run"
    And the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the following model responses are queued:
      | type     | tool_call | arguments                      | content      | model |
      | toolCall | comm__say | {"text": "The lens is clean."} |              | echo  |
      | toolCall | exec__run | {"command": "echo hi"}         |              | echo  |
      | text     |           |                                | All is well. | echo  |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with body:
      """
      {"text": "Check the beacon"}
      """
    Then the Lido event stream delivers:
      | type      | session     | text               | tool      |
      | chatter   | lido-beacon | The lens is clean. |           |
      | tool-call | lido-beacon |                    | exec__run |
      | reply     | lido-beacon | All is well.       |           |
      | turn-end  | lido-beacon |                    |           |
    When the client sends GET "/lido/api/sessions/lido-beacon"
    Then the response JSON contains:
      | path            | expected             |
      | messages.0.text | "Check the beacon"   |
      | messages.1.role | "assistant"          |
      | messages.1.text | "The lens is clean." |
      | messages.2.tool | "exec__run"          |
      | messages.3.text | "All is well."       |
