Feature: Lido files travel with the user's message
  An uploaded file stays in its session's attachment folder and its reference
  can be used only by that session.

  Background:
    Given an Isaac root at "target/test-state"
    And config:
      | defaults.frequencies.crew | cordelia |
    And the following sessions exist:
      | name        | crew     |
      | lido-beacon | cordelia |
      | lido-other  | cordelia |

  Scenario: uploading a photo stores its bytes and returns its metadata
    When Lido uploads "lamp.png" with media type "image/png" and bytes "beacon" to "lido-beacon"
    Then Lido replies with status 201
    And Lido's uploaded file has name "lamp.png" media type "image/png" and 6 bytes
    And Lido can read the uploaded bytes from "lido-beacon"

  Scenario: an unsafe file name is refused
    When Lido uploads "../secret.png" with media type "image/png" and bytes "beacon" to "lido-beacon"
    Then Lido replies with status 400

  Scenario: a file larger than 20 MB is refused
    When Lido uploads "lamp.png" with media type "image/png" and 20971521 bytes to "lido-beacon"
    Then Lido replies with status 413

  Scenario: a file id in a message resolves to a saved path
    Given Lido uploaded "lamp.png" with media type "image/png" and bytes "beacon" to "lido-beacon"
    When Lido sends "Check the lamp" with that file to "lido-beacon"
    Then Lido replies with status 202
    And Lido dispatches the uploaded file under "lido-beacon"

  Scenario: a file id from another session is refused
    Given Lido uploaded "lamp.png" with media type "image/png" and bytes "beacon" to "lido-beacon"
    When Lido sends "Check the lamp" with that file to "lido-other"
    Then Lido replies with status 400

  Scenario: a user message with an attachment is visible in history
    Given Lido uploaded "lamp.png" with media type "image/png" and bytes "beacon" to "lido-beacon"
    And Lido has a user message "Check the lamp" with that file in "lido-beacon"
    When Lido opens "lido-beacon"
    Then Lido's history shows "lamp.png" on the user message
