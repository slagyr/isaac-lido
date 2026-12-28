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
  (it "keeps a fenced command under the first numbered step and continues counting"
    (let [tree (sut/render "1. Check the lantern:\n   ```sh\n   bb lantern --pier north\n   ```\n2. Log the fuel\n3. Check the fog horn")
          list (first tree)]
      (should= :ol (first list))
      (should= 3 (count (rest list)))
      (should (tag? :div.code-block (second list)))
      (should (tag? :button.copy-code (second list)))
      (should (tag? :pre (second list)))
      (should= [:code "bb lantern --pier north"] (first (filter #(and (vector? %) (= :code (first %))) (nodes (second list)))))))
  (it "colors a language fence under a bullet"
    (let [tree (sut/render "- Plant seeds\n  ```clojure\n  (def crop {:peas 3})\n  ```\n- Water seeds")]
      (should= 2 (count (rest (first tree))))
      (should (tag? :span.tok-keyword (second (first tree))))
      (should (tag? :span.tok-number (second (first tree))))))
  (it "keeps a second indented paragraph in its item"
    (let [tree (sut/render "1. Check the lantern\n\n   Fuel lasts until dawn.\n2. Log the fuel")]
      (should= 2 (count (rest (first tree))))
      (should (tag? :p (second (first tree))))))
  (it "nests a list one level inside its parent item"
    (let [tree (sut/render "- Check the lantern\n  - Fill the tank\n  - Test the wick\n- Log the fuel")]
      (should= 2 (count (rest (first tree))))
      (should= 2 (count (rest (first (filter #(and (vector? %) (= :ul (first %)))
                                               (rest (nodes (second (first tree)))))))))))
  (it "ends a list before a column-zero fence"
    (let [tree (sut/render "1. Check the lantern\n```sh\nbb lantern\n```\nAfterward")]
      (should= [:ol [:li "Check the lantern"]] (first tree))
      (should= :div.code-block (first (second tree)))
      (should= [:p "Afterward"] (last tree))))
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

(describe "reply tables"
  (it "renders file rows with a right-aligned count and inline code"
    (let [tree (sut/render "| File | Lines |\n|------|------:|\n| `src/garden.clj` | 42 |")]
      (should (tag? :table tree))
      (should (tag? :thead tree))
      (should (tag? :tbody tree))
      (should (tag? :th.align-right tree))
      (should (tag? :td.align-right tree))
      (should (tag? :code tree))))
  (it "accepts optional outer pipes, centered and left columns, and trims ragged rows"
    (should= [[:div.table-scroll
               [:table
                [:thead [:tr [:th.align-left "Name"] [:th.align-center "Count"]]]
                [:tbody [:tr [:td.align-left "Seed"] [:td.align-center ""]]
                 [:tr [:td.align-left "Root"] [:td.align-center "4"]]]]]]
             (sut/render "Name | Count\n:--- | :---:\nSeed\nRoot | 4 | ignored")))
  (it "keeps escaped pipes in cells and formats bold, italic and links"
    (let [tree (sut/render "Thing | Info\n--- | ---\nA\\|B | **bold** *leaf* [catalog](https://example.com)")]
      (should (some #(= [:td "A|B"] %) (nodes tree)))
      (should (tag? :strong tree))
      (should (tag? :em tree))
      (should (tag? :a tree))))
  (it "leaves a row without a delimiter as prose"
    (let [tree (sut/render "Name | Count\nSeed | 4")]
      (should-not (tag? :table tree))
      (should= [[:p "Name | Count Seed | 4"]] tree)))
  (it "keeps pipe tables inside code fences as code"
    (let [tree (sut/render "```\n| A | B |\n|---|---|\n| x | y |\n```")]
      (should-not (tag? :table tree))
      (should (tag? :pre tree))))
  (it "stops a table before the following paragraph or list"
    (should= [[:div.table-scroll
               [:table [:thead [:tr [:th "A"] [:th "B"]]]
                [:tbody [:tr [:td "x"] [:td "y"]]]]]
              [:p "Following text"] [:ul [:li "next"]]]
             (sut/render "A | B\n--- | ---\nx | y\n\nFollowing text\n- next")))
  (it "rejects an invalid delimiter"
    (should-not (tag? :table (sut/render "A | B\n-- | ---\nx | y")))))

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

(defn- code-text [node]
  (when (tag? :pre node)
    (apply str (filter string? (nodes (last node))))))

(defn- parts
  "Each part of a prompt: plain text as is, a code block as [:code its-text]."
  [text]
  (mapv #(if (string? %) % [:code (code-text %)]) (sut/fenced-text text)))

(describe "code fences in the reader's own words"
  (it "leaves text without a fence exactly as typed"
    (should= ["## plain\n  *kept*  \n"] (sut/fenced-text "## plain\n  *kept*  \n"))
    (should= [""] (sut/fenced-text nil)))
  (it "shows a fence as a code block between the words around it"
    (should= ["Run this:" [:code "bb lantern\n\n  --pier north"] "Then *wait*."]
             (parts "Run this:\n```\nbb lantern\n\n  --pier north\n```\nThen *wait*.")))
  (it "shows every fence"
    (should= [[:code "one"] "and" [:code "two"]] (parts "```\none\n```\nand\n```\ntwo\n```")))
  (it "colors by the fence's language and leaves the language out of the code"
    (let [result (sut/fenced-text "```clojure\n(def crop {:peas 3})\n```")]
      (should= "(def crop {:peas 3})" (code-text (first result)))
      (should (tag? :span.tok-keyword result))))
  (it "takes a fence that opens or closes on a line with code"
    (should= ["Try" [:code "bb lantern"] "now"] (parts "Try ```bb lantern``` now"))
    (should= [[:code "(light\n  :beacon)"]] (parts "```(light\n  :beacon)```")))
  (it "runs a fence nobody closed to the end, but only when it starts a line"
    (should= ["Log:" [:code "lit\nsteady"]] (parts "Log:\n```\nlit\nsteady"))
    (should= ["I type ``` in my prompt"] (sut/fenced-text "I type ``` in my prompt")))
  (it "leaves an empty fence as typed"
    (should= ["```"] (sut/fenced-text "```"))
    (should= ["``````"] (sut/fenced-text "``````"))))
