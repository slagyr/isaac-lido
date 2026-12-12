(ns isaac.lido.attachments-steps
  (:require [gherclj.core :refer [defgiven defwhen defthen helper!]]
            [isaac.lido.helpers.attachments]))

(helper! isaac.lido.helpers.attachments)

(defgiven "Lido uploaded {name:string} with media type {media:string} and bytes {content:string} to {session:string}"
  isaac.lido.helpers.attachments/upload-text!)
(defwhen "Lido uploads {name:string} with media type {media:string} and bytes {content:string} to {session:string}"
  isaac.lido.helpers.attachments/upload-text!)
(defwhen "Lido uploads {name:string} with media type {media:string} and {count:int} bytes to {session:string}"
  isaac.lido.helpers.attachments/upload-sized!)
(defwhen "Lido sends {text:string} with that file to {session:string}"
  isaac.lido.helpers.attachments/send!)
(defgiven "Lido has a user message {text:string} with that file in {session:string}"
  isaac.lido.helpers.attachments/seed-user-message!)
(defwhen "Lido opens {session:string}" isaac.lido.helpers.attachments/open!)
(defthen "Lido replies with status {status:int}" isaac.lido.helpers.attachments/status)
(defthen "Lido's uploaded file has name {name:string} media type {media:string} and {bytes:int} bytes"
  isaac.lido.helpers.attachments/metadata)
(defthen "Lido can read the uploaded bytes from {session:string}"
  isaac.lido.helpers.attachments/read-bytes)
(defthen "Lido dispatches the uploaded file under {session:string}"
  isaac.lido.helpers.attachments/dispatched)
(defthen "Lido's history shows {name:string} on the user message"
  isaac.lido.helpers.attachments/history)
