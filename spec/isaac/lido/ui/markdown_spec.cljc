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
    (should= [[:pre [:code "(plant :beets)"]]] (sut/render "```\n(plant :beets)")))
  (it "colors recognized code tokens"
    (let [tree (sut/render "```clojure\n(def harvest {:lettuce 3}) ; today\n```")]
      (should (tag? :span.tok-keyword tree))
      (should (tag? :span.tok-number tree))
      (should (tag? :span.tok-comment tree))))
  (it "leaves unknown languages uncolored"
    (should= [[:pre [:code "abc 123"]]] (sut/render "```unknown\nabc 123\n```")))
  (it "colors JavaScript strings"
    (should (tag? :span.tok-string (sut/render "```js\nconst veg = \"kale\";\n```")))))
