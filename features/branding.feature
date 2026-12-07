Feature: A host brands its own page
  Each host names its page, gives it an icon and sets its colors in config:
  `:lido {:text {:title …} :icon … :colors {…}}`. The title shows in the top
  bar and the browser tab. The icon, a file under the Isaac root, is the tab
  icon and sits on the empty home screen; Lido serves it at `/lido/icon`,
  public like the page shell. Each color overrides the skin variable of the
  same name, so a host gets its own colors without a new skin file. With
  none of them set the page is plain Isaac: the title "Isaac", the default
  skin and no icon. Page scenarios render Lido's views directly (the same
  .cljc the browser runs).

  Background:
    Given an Isaac root at "target/test-state"

  @wip
  Scenario: the host's icon is served and named in the settings
    Given the isaac file "config/lido/lantern.svg" exists with:
      """
      <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><circle cx="5" cy="5" r="4"/></svg>
      """
    And config:
      | lido.icon | config/lido/lantern.svg |
    And the Isaac server is started
    When the client sends GET "/lido/api/settings"
    Then the response status is 200
    And the response JSON contains:
      | path | expected     |
      | icon | "/lido/icon" |
    When a GET request is made to "/lido/icon"
    Then the response status is 200
    And the response header "Content-Type" matches "image/svg"

  @wip
  Scenario: the host's colors override the skin's
    Given config:
      | lido.colors.accent | "#2f6f8f" |
      | lido.colors.panel  | "#f4efe6" |
    And the Isaac server is started
    When the client sends GET "/lido/api/settings"
    Then the response status is 200
    And the response JSON contains:
      | path          | expected  |
      | colors.accent | "#2f6f8f" |
      | colors.panel  | "#f4efe6" |

  @wip
  Scenario: with no title set, the top bar says Isaac
    Given the page has session "lido-beacon" open with "cordelia"
    When the page renders the conversation
    Then the page shows:
      | element         | text  |
      | span.site-title | Isaac |

  @wip
  Scenario: on a host with auth, the icon loads before sign-in
    Given the isaac file "config/lido/lantern.svg" exists with:
      """
      <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><circle cx="5" cy="5" r="4"/></svg>
      """
    And config:
      | http.host   | 0.0.0.0                                                                |
      | http.public | #{"/lido" "/lido/icon" "/lido/public/*" "/lido/ui/*" "/lido/widget/*"} |
      | lido.icon   | config/lido/lantern.svg                                                |
    And principal "phone" is configured with secret "phone-secret" and scopes "lido"
    And the Isaac server is started
    When the client sends GET "/lido/icon"
    Then the response status is 200
