Feature: Every Lido page has a URL
  A page the reader can refresh has a URL of its own: /lido is home (a new
  session with the default crew), /lido/sessions/<id> is that session, and
  /lido/crews/<crew>/new is a new session with that crew. Opening a session
  changes the URL, Back and Forward move between sessions, and reloading
  brings back the same page. Menus, the search window and settings are
  ephemeral and have no URL. The host serves the page shell at every page
  URL; the shell holds no data, so the operator lists those paths under
  `http.public` like /lido itself. Page scenarios render Lido's views
  directly (the same .cljc the browser runs).

  @wip
  Scenario: a session's URL and a new-session URL load the page before sign-in
    Given an Isaac root at "target/test-state"
    And config:
      | http.host   | 0.0.0.0                                                                                              |
      | http.public | #{"/lido" "/lido/sessions/*" "/lido/crews/*" "/lido/public/*" "/lido/ui/*" "/lido/widget/*"} |
    And principal "phone" is configured with secret "phone-secret" and scopes "lido"
    And the Isaac server is started
    When the client sends GET "/lido/sessions/lido-beacon"
    Then the response status is 200
    And the response header "Content-Type" matches "text/html"
    When the client sends GET "/lido/crews/cordelia/new"
    Then the response status is 200

  @wip
  Scenario: a session in the sidebar is a link to its URL
    Given the page applies the action [:crews/loaded] with:
      """
      {:crews ["cordelia"] :default "cordelia"}
      """
    And the page applies the action [:crew/open "cordelia"]
    When the page applies the action [:crew-sessions/loaded] with:
      """
      {:crew "cordelia" :sessions [{:id "discord-417" :label "Is the beacon lit?" :crew "cordelia"}]}
      """
    Then the page shows:
      | element | text               | href                       |
      | a       | Is the beacon lit? | /lido/sessions/discord-417 |

  @wip
  Scenario: a new-session URL starts a session with that crew
    Given the page applies the action [:crews/loaded] with:
      """
      {:crews ["cordelia" "atticus"] :default "cordelia"}
      """
    When the page applies the action [:route/changed] with:
      """
      "/lido/crews/atticus/new"
      """
    Then the page shows:
      | element           | text    |
      | span.session-crew | atticus |

  @wip
  Scenario: a URL for a session that doesn't exist says so
    Given the page applies the action [:crews/loaded] with:
      """
      {:crews ["cordelia"] :default "cordelia"}
      """
    When the page applies the action [:session/not-found] with:
      """
      "lido-gone"
      """
    Then the page shows:
      | element      | text              |
      | h2.not-found  | Session not found |
