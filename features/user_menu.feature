Feature: The user menu and settings
  The top bar's right end holds one user menu with Settings and Sign out.
  Settings is a short sheet of two dropdowns: how much tool detail shows
  (hidden, collapsed or expanded) and which crew new sessions talk to (the
  host default or any crew). An open session names its crew in the top bar,
  next to its title. Page scenarios render Lido's views directly (the same
  .cljc the browser runs).

  @wip
  Scenario: the user menu holds Settings and Sign out
    Given the page has session "lido-beacon" open with "cordelia"
    When the page applies the action [:user-menu/toggle]
    Then the page shows:
      | element               | text     |
      | button.user-menu-item | Settings |
      | button.user-menu-item | Sign out |

  @wip
  Scenario: settings are two dropdowns
    Given the page has session "lido-beacon" open with "cordelia"
    When the page applies the action [:settings/open]
    Then the page shows:
      | element | text         |
      | option  | Hidden       |
      | option  | Collapsed    |
      | option  | Expanded     |
      | option  | Host default |

  @wip
  Scenario: an open session names its crew in the top bar
    Given the page has session "lido-beacon" open with "cordelia"
    When the page renders the conversation
    Then the page shows:
      | element           | text     |
      | span.session-crew | cordelia |
