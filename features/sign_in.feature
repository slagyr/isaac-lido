Feature: Signing in to Lido
  Lido's config lists the sign-in methods it accepts under `lido.sign-in`.
  `:token` is the pasted token: any principal holding the `:lido` scope.
  Any other name is an OIDC trust rule defined once under
  `http.auth.identity`, such as a Google sign-in. With nothing listed, Lido
  accepts the pasted token only. A caller admitted by a method Lido does
  not list is refused, even though the host accepts them elsewhere. The
  page asks which methods to offer before anyone is signed in, at a door
  the operator opens with the page's other doors. Once signed in, Lido
  knows who the person is, and a message they send records them as the one
  who started the turn. Page scenarios render Lido's views directly (the
  same .cljc the browser runs).

  Background:
    Given an Isaac root at "target/test-state"
    And config:
      | http.host                                              | 0.0.0.0                                                                    |
      | http.public                                            | #{"/lido" "/lido/sign-in" "/lido/public/*" "/lido/ui/*" "/lido/widget/*"} |
      | http.auth.identity.lantern-staff.issuer                | https://accounts.lantern.test                                              |
      | http.auth.identity.lantern-staff.jwks                  | https://accounts.lantern.test/certs                                        |
      | http.auth.identity.lantern-staff.audience              | projects/harbor/topics/push                                                |
      | http.auth.identity.lantern-staff.claims.email          | #{"ada@harbor.test" "grace@harbor.test"}                                    |
      | http.auth.identity.lantern-staff.claims.email_verified | true                                                                       |
      | http.auth.identity.lantern-staff.principal.name-claim  | email                                                                      |
      | http.auth.identity.lantern-staff.principal.scopes      | #{:lido}                                                                   |
      | defaults.frequencies.crew                              | cordelia                                                                   |
    And the isaac EDN file "config/crew/cordelia.edn" exists with:
      | path  | value            |
      | model | echo             |
      | soul  | You are Cordelia |
    And principal "phone" is configured with secret "phone-secret" and scopes "lido"
    And no OIDC trust rule is registered by any module
    And the JWKS stub serves the issuer key

  Scenario: the page learns which sign-in methods to offer before anyone is signed in
    Given config:
      | lido.sign-in | [:token :lantern-staff] |
    And the Isaac server is started
    When the client sends GET "/lido/sign-in"
    Then the response status is 200
    And the response JSON contains:
      | path                | expected                        |
      | methods.0.type      | "token"                         |
      | methods.1.type      | "oidc"                          |
      | methods.1.id        | "lantern-staff"                 |
      | methods.1.issuer    | "https://accounts.lantern.test" |
      | methods.1.client-id | "projects/harbor/topics/push"   |

  Scenario: every listed method opens Lido
    Given config:
      | lido.sign-in | [:token :lantern-staff] |
    And the Isaac server is started
    And a signed JWT bearer with claims:
      | email | ada@harbor.test |
    When the client sends GET "/lido/api/widgets" with the signed JWT
    Then the response status is 200
    When the client sends GET "/lido/api/widgets" with header "Authorization: Bearer phone-secret"
    Then the response status is 200

  Scenario: with no methods listed, Lido accepts the pasted token only
    Given the Isaac server is started
    And a signed JWT bearer with claims:
      | email | ada@harbor.test |
    When the client sends GET "/lido/api/widgets" with the signed JWT
    Then the response status is 403
    When the client sends GET "/lido/api/widgets" with header "Authorization: Bearer phone-secret"
    Then the response status is 200

  Scenario: a host that lists only the trust rule refuses the pasted token
    Given config:
      | lido.sign-in | [:lantern-staff] |
    And the Isaac server is started
    When the client sends GET "/lido/api/widgets" with header "Authorization: Bearer phone-secret"
    Then the response status is 403

  Scenario: Lido tells the page who is signed in
    Given config:
      | lido.sign-in | [:token :lantern-staff] |
    And the Isaac server is started
    And a signed JWT bearer with claims:
      | email   | ada@harbor.test                  |
      | name    | Ada Lovelace                     |
      | picture | https://harbor.test/ada.png      |
    When the client sends GET "/lido/api/me" with the signed JWT
    Then the response status is 200
    And the response JSON contains:
      | path    | expected                      |
      | id      | "ada@harbor.test"             |
      | name    | "Ada Lovelace"                |
      | email   | "ada@harbor.test"             |
      | picture | "https://harbor.test/ada.png" |
      | method  | "lantern-staff"               |
    When the client sends GET "/lido/api/me" with header "Authorization: Bearer phone-secret"
    Then the response JSON contains:
      | path   | expected |
      | id     | "phone"  |
      | name   | "phone"  |
      | method | "token"  |

  Scenario: a message records the signed-in person as the one who started the turn
    Given the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
    And the following model responses are queued:
      | type | content         | model |
      | text | Lit and steady. | echo  |
    And the Isaac server is started
    And the client opens the Lido event stream
    When the client sends POST "/lido/api/sessions/lido-beacon/messages" with header "Authorization: Bearer phone-secret" and body:
      """
      {"text": "Is the beacon lit?"}
      """
    Then the response status is 202
    And the Lido event stream delivers:
      | type     | session     |
      | turn-end | lido-beacon |
    And the latest turn on session "lido-beacon" matches:
      | from.kind | http  |
      | from.id   | phone |

  Scenario: unknown sign-in methods fail config validation
    Given config:
      | lido.sign-in | [:token :foghorn] |
    When isaac is run with "config validate"
    Then the stderr matches:
      | pattern                |
      | lido\.sign-in.*foghorn |
    And the exit code is 1

  Scenario: the sign-in page offers each method the host lists
    When the page applies the action [:sign-out]
    And the page applies the action [:sign-in/methods] with:
      """
      [{:type "token"} {:type "oidc" :id "harbor-google" :issuer "https://accounts.google.com" :client-id "harbor.apps.googleusercontent.com"}]
      """
    Then the page shows:
      | element              | text                |
      | label                | Token               |
      | p.sign-in-with       | Sign in with Google |

  Scenario: the user menu names who is signed in
    Given the page has session "lido-beacon" open with "cordelia"
    When the page applies the action [:me/loaded] with:
      """
      {:id "ada@harbor.test" :name "Ada Lovelace" :email "ada@harbor.test"}
      """
    And the page applies the action [:user-menu/toggle]
    Then the page shows:
      | element            | text            |
      | div.user-menu-who  | Ada Lovelace    |
      | button.user-menu-item | Sign out     |

  @wip
  Scenario: a sign-in the server stops accepting sends the reader back to sign in, saying why
    Given the page has session "lido-beacon" open with "cordelia"
    When the page applies the action [:me/loaded] with:
      """
      {:id "ada@harbor.test" :name "Ada Lovelace" :email "ada@harbor.test" :method "lantern-staff"}
      """
    And the page applies the action [:auth/rejected]
    Then the page shows:
      | element      | text                                     |
      | p.auth-error | Your sign-in has expired. Sign in again. |
