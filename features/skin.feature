Feature: Lido's colors come from a skin
  Every color the page uses lives in one skin file of CSS custom properties,
  light and dark. Graphite & Sage is the default skin. The page's own styles
  and code name only skin variables, so a new skin is one new file
  (isaac-cetc). Page scenarios render Lido's views directly (the same .cljc
  the browser runs).

  Background:
    Given an Isaac root at "target/test-state"

  @wip
  Scenario: the default skin is served as CSS
    When a GET request is made to "/lido/public/skins/graphite-sage.css"
    Then the response status is 200
    And the response header "Content-Type" matches "text/css"

  @wip
  Scenario: a crew's color is a skin variable, the same one every time
    Given the page lists the sessions:
      | id            | label            | crew     |
      | lido-garden   | Garden report    | cordelia |
      | lido-seeds    | Seed catalog     | atticus  |
      | lido-composer | Fix the composer | zane     |
    When the page renders the conversation
    Then the page shows:
      | element     | text | background-color |
      | span.avatar | C    | var(--crew-5)    |
      | span.avatar | A    | var(--crew-1)    |
      | span.avatar | Z    | var(--crew-6)    |
