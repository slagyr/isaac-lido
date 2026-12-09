Feature: Several sessions on screen
  The layout button (beside + and search in the sidebar) puts sessions on
  screen as equal panes, at most four columns and two rows: 1, 2, 3 or 4
  across, or 2×2, 3×2 (6) and 4×2 (8). New panes fill with the reader's most recent sessions that aren't
  already on screen; a pane with nothing to fill it offers recent sessions
  and a new session instead. One pane is focused: a sidebar click opens
  its session there. Panes have no header bar: each floats its title and
  a close button. The URL holds the panes, so a reload brings them back.
  The sidebar folds to a rail. Page scenarios render Lido's views
  directly (the same .cljc the browser runs).

  Scenario: the layout menu offers one to eight sessions, up to four across and two rows
    Given the page lists the sessions:
      | id          | label              | crew     |
      | lido-beacon | Beacon maintenance | cordelia |
    When the page applies the action [:layout-menu/toggle]
    Then the page shows:
      | element              | text |
      | button.layout-option | 1    |
      | button.layout-option | 2    |
      | button.layout-option | 3    |
      | button.layout-option | 4    |
      | button.layout-option | 2×2  |
      | button.layout-option | 6    |
      | button.layout-option | 8    |

  Scenario: a bigger layout fills new panes with recent sessions not on screen
    Given the page lists the sessions:
      | id          | label              | crew     |
      | lido-beacon | Beacon maintenance | cordelia |
      | discord-417 | Is the beacon lit? | cordelia |
      | lido-seeds  | Seed order         | atticus  |
    And the page applies the action [:session/open "lido-beacon"]
    When the page applies the action [:layout/set 3]
    Then the page shows:
      | element         | text               |
      | span.pane-title | Beacon maintenance |
      | span.pane-title | Is the beacon lit? |
      | span.pane-title | Seed order         |

  Scenario: a pane with no session to fill it offers recent sessions and a new one
    Given the page lists the sessions:
      | id          | label              | crew     |
      | lido-beacon | Beacon maintenance | cordelia |
      | discord-417 | Is the beacon lit? | cordelia |
    And the page applies the action [:session/open "lido-beacon"]
    When the page applies the action [:layout/set 4]
    Then the page shows:
      | element         | text                |
      | p.slot-heading  | Open a session here |

  Scenario: a sidebar click opens its session in the focused pane
    Given the page lists the sessions:
      | id          | label              | crew     |
      | lido-beacon | Beacon maintenance | cordelia |
      | discord-417 | Is the beacon lit? | cordelia |
      | lido-seeds  | Seed order         | atticus  |
    And the page applies the action [:session/open "lido-beacon"]
    And the page applies the action [:layout/set 2]
    And the page applies the action [:pane/focus 1]
    When the page applies the action [:session/open "lido-seeds"]
    Then the page shows:
      | element         | text               |
      | span.pane-title | Beacon maintenance |
      | span.pane-title | Seed order         |

  Scenario: closing a pane leaves a place to open another session
    Given the page lists the sessions:
      | id          | label              | crew     |
      | lido-beacon | Beacon maintenance | cordelia |
      | discord-417 | Is the beacon lit? | cordelia |
    And the page applies the action [:session/open "lido-beacon"]
    And the page applies the action [:layout/set 2]
    When the page applies the action [:pane/close 1]
    Then the page shows:
      | element         | text                |
      | span.pane-title | Beacon maintenance  |
      | p.slot-heading  | Open a session here |

  Scenario: a reply streams into its own session's pane
    Given the page lists the sessions:
      | id          | label              | crew     |
      | lido-beacon | Beacon maintenance | cordelia |
      | discord-417 | Is the beacon lit? | cordelia |
    And the page applies the action [:session/open "lido-beacon"]
    And the page applies the action [:layout/set 2]
    When the page receives the stream event:
      | type  | session     | text                |
      | reply | discord-417 | Lit since dusk.     |
    Then the page shows:
      | element           | text            |
      | div.message       | Lit since dusk. |

  Scenario: the URL brings the panes back
    Given the page lists the sessions:
      | id          | label              | crew     |
      | lido-beacon | Beacon maintenance | cordelia |
      | lido-seeds  | Seed order         | atticus  |
    When the page applies the action [:route/changed "/lido/sessions/lido-seeds?panes=lido-beacon,lido-seeds&layout=2"]
    Then the page shows:
      | element         | text               |
      | span.pane-title | Beacon maintenance |
      | span.pane-title | Seed order         |

  Scenario: the sidebar folds to a rail
    Given the page lists the sessions:
      | id          | label              | crew     |
      | lido-beacon | Beacon maintenance | cordelia |
    When the page applies the action [:sidebar/toggle]
    Then the page shows:
      | element           | text |
      | nav.sessions-rail |      |
