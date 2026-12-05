(ns clojure.data)
;; Scittle stand-in: clojure.data isn't bundled. Enough for speclj's failure diffs.
(defn diff [a b] (if (= a b) [nil nil a] [a b nil]))
