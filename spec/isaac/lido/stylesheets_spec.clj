(ns isaac.lido.stylesheets-spec
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [speclj.core :refer [describe it should should-not should=]]))

(defn- depths [css]
  (reductions + 0 (keep {\{ 1 \} -1} (str/replace css #"(?s)/\*.*?\*/" ""))))

(describe "stylesheets"
  ;; A lost brace silently swallows the rest of a sheet into the block above it
  ;; (2026-12-08: half of lido.css ended up dark-mode-only).
  (it "every Lido stylesheet closes each block it opens"
    (doseq [file (->> (file-seq (io/file "resources/isaac/lido/public"))
                      (filter #(str/ends-with? (.getName %) ".css")))
            :let [ds (depths (slurp file))]]
      (should= [(.getPath file) 0 true] [(.getPath file) (last ds) (every? #(>= % 0) ds)])))

  ;; 2026-12-10: an unconditional `.sessions { position: relative; }` (for the desktop drag handle)
  ;; pulled the phone drawer into the grid: it squeezed the crew list to nothing and gave the
  ;; conversation an auto-height row, so on iOS the page scrolled instead of the transcript.
  (it "keeps the phone sessions drawer out of the page grid"
    (let [split (slurp "resources/isaac/lido/public/split.css")
          top-level (str/replace split #"(?s)@media[^{]*\{(?:[^{}]*\{[^{}]*\})*[^{}]*\}" "")]
      (should-not (re-find #"(?m)^\.sessions\s*\{[^}]*position:\s*relative" top-level))
      (should (re-find #"\.sessions\.visible\s*\{[^}]*position:\s*fixed" split))
      (should (re-find #"html, body \{[^}]*overscroll-behavior:\s*none" split)))))

