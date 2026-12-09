(ns isaac.lido.stylesheets-spec
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [speclj.core :refer [describe it should=]]))

(defn- depths [css]
  (reductions + 0 (keep {\{ 1 \} -1} (str/replace css #"(?s)/\*.*?\*/" ""))))

(describe "stylesheets"
  ;; A lost brace silently swallows the rest of a sheet into the block above it
  ;; (2026-12-08: half of lido.css ended up dark-mode-only).
  (it "every Lido stylesheet closes each block it opens"
    (doseq [file (->> (file-seq (io/file "resources/isaac/lido/public"))
                      (filter #(str/ends-with? (.getName %) ".css")))
            :let [ds (depths (slurp file))]]
      (should= [(.getPath file) 0 true] [(.getPath file) (last ds) (every? #(>= % 0) ds)]))))
