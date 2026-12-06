Feature: Lido's doors on a host with auth turned on
  A browser fetches Lido's page shell, stylesheet, scripts and widget scripts
  before it can sign in, so Lido declares those routes public and the
  operator opens them by listing them under `http.public`. The page then
  signs in with a token holding the `:lido` scope and sends it on every call
  to `/lido/api`, which is never public (isaac-9kjh). An opened widget door
  answers a widget that isn't there with 404, not 401.

  Background:
    Given an Isaac root at "target/test-state"
    And config:
      | http.host   | 0.0.0.0                                                          |
      | http.public | #{"/lido" "/lido/public/*" "/lido/ui/*" "/lido/widget/*"} |
    And principal "phone" is configured with secret "phone-secret" and scopes "lido"
    And principal "ci" is configured with secret "ci-secret" and scopes "hail/send"
    And the Isaac server is started

  @wip
  Scenario: an opened page loads in a browser that holds no token yet
    When the client sends GET "/lido"
    Then the response status is 200
    When the client sends GET "/lido/public/lido.css"
    Then the response status is 200
    When the client sends GET "/lido/ui/app.cljs"
    Then the response status is 200
    When the client sends GET "/lido/widget/marigold/ghost"
    Then the response status is 404

  Scenario: the API answers only a token with the lido scope
    When the client sends GET "/lido/api/widgets"
    Then the response status is 401
    When the client sends GET "/lido/api/widgets" with header "Authorization: Bearer ci-secret"
    Then the response status is 403
    When the client sends GET "/lido/api/widgets" with header "Authorization: Bearer phone-secret"
    Then the response status is 200
