(ns isaac.lido.ui.widgets-spec
  (:require [isaac.lido.ui.widgets :as sut]
            [speclj.core #?(:clj :refer :cljs :refer-macros) [describe it before should= should-contain]]))

(describe "page widget registry"

  (before (sut/clear!))

  (it "a widget registers a render function under its id"
    (sut/register! :marigold/beacon {:title "Beacon" :render (fn [_] [:p "Lit"])})
    (should= [{:id :marigold/beacon :title "Beacon" :view [:p "Lit"]}]
             (sut/render-all {})))

  (it "renders each widget against the page state"
    (sut/register! :marigold/sextant {:title "Sextant" :render (fn [{:keys [sessions]}] [:p (count sessions) " sessions"])})
    (should= [:p 2 " sessions"] (:view (first (sut/render-all {:sessions [{} {}]})))))

  (it "renders widgets in id order"
    (sut/register! :marigold/sextant {:title "Sextant" :render (fn [_] [:p])})
    (sut/register! :marigold/beacon {:title "Beacon" :render (fn [_] [:p])})
    (should= [:marigold/beacon :marigold/sextant] (map :id (sut/render-all {}))))

  (it "a widget that throws shows an error box instead of breaking the page"
    (sut/register! :marigold/broken {:title "Broken" :render (fn [_] (throw (ex-info "the lens is cracked" {})))})
    (let [[{:keys [view]}] (sut/render-all {})]
      (should= :p.widget-error (first view))
      (should-contain "the lens is cracked" (second view)))))
