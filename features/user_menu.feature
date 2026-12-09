Feature: The user menu and settings
  The top bar's right end holds one user menu with Settings and Sign out.
  Settings is a short sheet: which crew new sessions talk to (the host
  default or any crew). Tool calls have no setting; they always fold into a
  summary line (isaac-lido tool cards). An open session names its crew in the top bar,
  next to its title. Page scenarios render Lido's views directly (the same
  .cljc the browser runs).

  Scenario: the user menu holds Settings and Sign out
    Given the page has session "lido-beacon" open with "cordelia"
    When the page applies the action [:user-menu/toggle]
    Then the page shows:
      | element               | text     |
      | button.user-menu-item | Settings |
      | button.user-menu-item | Sign out |

  Scenario: settings choose the crew new sessions talk to
    Given the page has session "lido-beacon" open with "cordelia"
    When the page applies the action [:settings/open]
    Then the page shows:
      | element | text         |
      | option  | Host default |

  Scenario: settings choose light, dark, or the system's appearance
    Given the page has session "lido-beacon" open with "cordelia"
    When the page applies the action [:settings/open]
    Then the page shows:
      | element | text   |
      | label   | Appearance |
      | option  | System |
      | option  | Light  |
      | option  | Dark   |

  Scenario: an open session names its crew in the top bar
    Given the page has session "lido-beacon" open with "cordelia"
    When the page renders the conversation
    Then the page shows:
      | element           | text     |
      | span.session-crew | cordelia |
