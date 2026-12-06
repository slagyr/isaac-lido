(ns isaac.lido.skin-spec
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [speclj.core :refer [describe it should should= should-not]]))

(def skin-path "resources/isaac/lido/public/skins/graphite-sage.css")
(def css-path "resources/isaac/lido/public/lido.css")
(def html-path "resources/isaac/lido/public/index.html")
(def views-path "src/isaac/lido/ui/views.cljc")

(defn- properties [css]
  (into {} (map (fn [[_ k v]] [k (str/upper-case v)])
                (re-seq #"(--[\w-]+):\s*(#[0-9a-fA-F]{6})\s*;" css))))

(defn- luminance [hex]
  (let [channels (map #(/ (Integer/parseInt % 16) 255.0) (re-seq #"[0-9A-Fa-f]{2}" (subs hex 1)))]
    (reduce + (map * [0.2126 0.7152 0.0722]
                   (map #(if (<= % 0.04045) (/ % 12.92) (Math/pow (/ (+ % 0.055) 1.055) 2.4)) channels)))))

(defn- contrast [a b]
  (let [[bright dark] (sort > [(luminance a) (luminance b)])]
    (/ (+ bright 0.05) (+ dark 0.05))))

(def text-pairs
  (concat (for [surface ["--bg" "--sidebar" "--panel" "--user-bubble"]]
            ["--ink" surface])
          (for [surface ["--bg" "--sidebar" "--panel" "--user-bubble" "--code-bg"]]
            ["--muted" surface])
          (for [surface ["--bg" "--panel"]] ["--accent" surface])
          (for [surface ["--bg" "--panel" "--code-bg"]] ["--error" surface])
          (for [token ["--tok-string" "--tok-comment" "--tok-number" "--tok-keyword"
                       "--diff-added" "--diff-removed"]]
            [token "--code-bg"])
          (for [i (range 8)] ["--crew-ink" (str "--crew-" i)])))

(describe "Graphite & Sage skin"
  (it "loads before the layout stylesheet"
    (let [html (slurp html-path)]
      (should (< (.indexOf html "/lido/public/skins/graphite-sage.css")
                 (.indexOf html "/lido/public/lido.css")))
      (should (not= -1 (.indexOf html "/lido/public/skins/graphite-sage.css")))))

  (it "contains colors only in the interchangeable skin"
    (should-not (re-find #"(?i)#[0-9a-f]{3,8}\b|\brgba?\s*\(|\bhsla?\s*\(" (slurp css-path)))
    (should-not (re-find #"(?i)#[0-9a-f]{3,8}\b|\brgba?\s*\(|\bhsla?\s*\(" (slurp views-path)))
    (should-not (re-find #"(?i)\b(?:background|color|border|fill|stroke):\s*(?!var\(|currentColor|transparent)#[0-9a-f]" (slurp skin-path))))

  (it "defines accessible text and surface colors in both schemes"
    (let [css (slurp skin-path)
          [light dark] (str/split css #"@media \(prefers-color-scheme: dark\)" 2)]
      (should dark)
      (doseq [scheme [light dark]
              [fg bg] text-pairs]
        (let [colors (properties scheme)]
          (should (contains? colors fg))
          (should (contains? colors bg))
          (should (>= (contrast (colors fg) (colors bg)) 4.5)))))))
