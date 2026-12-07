(ns isaac.lido.ui.markdown-spec
  (:require [isaac.lido.ui.markdown :as sut]
            [speclj.core #?(:clj :refer :cljs :refer-macros) [describe it should= should should-not]]))

(defn- nodes [tree]
  (tree-seq #(or (vector? %) (seq? %)) seq tree))

(defn- tag? [tag tree]
  (some #(and (vector? %) (= tag (first %))) (nodes tree)))

(describe "reply markdown"
  (it "renders headings and paragraphs"
    (should= [[:h2 "Garden"] [:p "Ready"]] (sut/render "## Garden\nReady")))
  (it "renders bold, italic and inline code together"
    (let [tree (sut/render "**bold *leaf*** and `ready`")]
      (should (tag? :strong tree))
      (should (tag? :em tree))
      (should (tag? :code tree))))
  (it "renders lists and quotes"
    (let [tree (sut/render "- carrots\n- radishes\n> dawn")]
      (should (tag? :ul tree))
      (should (tag? :blockquote tree))))
  (it "opens links without access to the opener"
    (should= [[:p [:a {:href "https://example.com" :target "_blank" :rel "noopener"} "catalog"]]]
             (sut/render "[catalog](https://example.com)")))
  (it "refuses javascript links"
    (should-not (tag? :a (sut/render "[x](javascript:alert(1))"))))
  (it "keeps HTML as text"
    (should= [[:p "<img src=x onerror=alert(1)>"]] (sut/render "<img src=x onerror=alert(1)>")))
  (it "keeps code from an unclosed fence"
    (let [tree (sut/render "```\n(plant :beets)")]
      (should (tag? :button.copy-code tree))
      (should (tag? :pre tree))
      (should (some #(= [:code "(plant :beets)"] %) (nodes tree)))))
  (it "colors recognized code tokens"
    (let [tree (sut/render "```clojure\n(def harvest {:lettuce 3}) ; today\n```")]
      (should (tag? :span.tok-keyword tree))
      (should (tag? :span.tok-number tree))
      (should (tag? :span.tok-comment tree))))
  (it "leaves unknown languages uncolored"
    (should (some #(= [:code "abc 123"] %) (nodes (sut/render "```unknown\nabc 123\n```")))))
  (it "colors JavaScript strings"
    (should (tag? :span.tok-string (sut/render "```js\nconst veg = \"kale\";\n```")))))

(describe "Gherkin fences"
  (it "recognizes all three named fences and untagged feature text"
    (doseq [language ["gherkin" "feature" "cucumber" ""]]
      (should (tag? :span.tok-keyword (sut/render (str "```" language "\nFeature: Harbor\n```"))))))
  (it "detects an untagged tag after blank lines and leaves unrelated code untouched"
    (should (tag? :span.tok-number (sut/highlight "\n  @smoke\nScenario: Wake" "")))
    (should= ["a = 2"] (sut/highlight "a = 2" "")))
  (it "colors keywords, tags, strings, comments, placeholders and table pipes"
    (let [source "Feature: Harbor\n  @smoke @night\n  Scenario Outline: Wake\n    Given a <crew> says \"hello\"\n    * a row\n    | <crew> | here |\n    # a comment"
          result (sut/highlight source "gherkin")]
      (doseq [tag [:span.tok-keyword :span.tok-number :span.tok-string :span.tok-comment]]
        (should (tag? tag result)))
      (should= source (apply str (map #(if (vector? %) (second %) %) result)))))
  (it "colors the whole multiline doc string and preserves its exact text"
    (let [source "Given a report\n  \"\"\"\n    first\n    second\n  \"\"\"\nThen done"
          result (sut/highlight source "feature")]
      (should (some #(and (vector? %) (= :span.tok-string (first %))
                          (= "\"\"\"\n    first\n    second\n  \"\"\"" (second %))) result))
      (should= source (apply str (map #(if (vector? %) (second %) %) result))))))
