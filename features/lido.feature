Feature: Lido's page on the HTTP host
  Lido is a web interface to Isaac. The HTTP host serves its page shell, the
  vendored Scittle runtime, the page's own namespaces as ClojureScript source,
  and the list of widgets other modules contribute.

  Background:
    Given an Isaac root at "target/test-state"

  Scenario: GET /lido serves the page shell
    When a GET request is made to "/lido"
    Then the response status is 200
    And the response header "Content-Type" matches "text/html"

  Scenario: the vendored Scittle runtime is served as JavaScript
    When a GET request is made to "/lido/public/vendor/scittle.js"
    Then the response status is 200
    And the response header "Content-Type" matches "javascript"

  Scenario: the page's namespaces are served as source
    When a GET request is made to "/lido/ui/app.cljs"
    Then the response status is 200
    And the response header "Content-Type" matches "text/plain"

  Scenario: the widget list includes Lido's built-in example widget
    When a GET request is made to "/lido/api/widgets"
    Then the response status is 200
    And the response header "Content-Type" matches "application/json"
    And the response body has a "widgets" key
    When a GET request is made to "/lido/widget/lido/about"
    Then the response status is 200

  Scenario: Lido serves nothing outside its own files
    When a GET request is made to "/lido/ui/http.clj"
    Then the response status is 404
    When a GET request is made to "/lido/widget/marigold/ghost"
    Then the response status is 404
