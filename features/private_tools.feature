Feature: Shared pages omit private Agenda activity
  Signing in to the page does not establish the audience of a promise.

  Background:
    Given an Isaac root at "target/test-state"
    And config:
      | http.host                 | 0.0.0.0  |
      | defaults.frequencies.crew | cordelia |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |
    And principal "phone" is configured with secret "phone-secret" and scopes "lido"
    And principal "tablet" is configured with secret "tablet-secret" and scopes "lido"
    And the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the Isaac server is started

  @wip
  Scenario: Two signed-in listeners receive only the public tool activity
    Given two Lido streams authenticated with "phone-secret" and "tablet-secret"
    When private Agenda and ordinary tool calls finish on "lido-beacon"
    Then both streams contain only the ordinary call and its result before the reply

  @wip
  Scenario: Neither reader sees a private tool row or a gap in history
    Given session "lido-beacon" contains a private Agenda call between two ordinary messages
    When the client sends GET "/lido/api/sessions/lido-beacon?limit=1" with header "Authorization: Bearer phone-secret"
    Then the response status is 200
    And the response JSON contains:
      | path            | expected |
      | messages.0.text | "Ready." |
      | before          | 1        |
    When the client sends GET "/lido/api/sessions/lido-beacon" with header "Authorization: Bearer tablet-secret"
    Then the response status is 200
    And the public session history contains only the two ordinary messages
