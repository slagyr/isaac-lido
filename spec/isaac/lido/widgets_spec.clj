(ns isaac.lido.widgets-spec
  (:require [isaac.lido.widgets :as sut]
            [speclj.core :refer :all]))

(describe "Lido widget registry"

  (before (sut/clear!))

  (it "starts empty"
    (should= [] (sut/widgets)))

  (it "registers a berth entry under its id"
    (sut/register-widget-entry! [:marigold/beacon {:title "Beacon" :script "marigold/beacon.cljs"}])
    (should= {:id :marigold/beacon :title "Beacon" :script "marigold/beacon.cljs"}
             (sut/widget :marigold/beacon)))

  (it "lists widgets in id order"
    (sut/register-widget-entry! [:marigold/sextant {:title "Sextant" :script "marigold/sextant.cljs"}])
    (sut/register-widget-entry! [:marigold/beacon {:title "Beacon" :script "marigold/beacon.cljs"}])
    (should= [:marigold/beacon :marigold/sextant] (map :id (sut/widgets))))

  (it "a later entry with the same id replaces the earlier one"
    (sut/register-widget-entry! [:marigold/beacon {:title "Beacon" :script "marigold/beacon.cljs"}])
    (sut/register-widget-entry! [:marigold/beacon {:title "Beacon II" :script "marigold/beacon2.cljs"}])
    (should= "Beacon II" (:title (sut/widget :marigold/beacon)))
    (should= 1 (count (sut/widgets))))

  (it "describes a widget for the page, with the URL its script is served at"
    (sut/register-widget-entry! [:marigold/beacon {:title "Beacon" :script "marigold/beacon.cljs"}])
    (should= [{:id "marigold/beacon" :title "Beacon" :src "/lido/widget/marigold/beacon"}]
             (sut/page-descriptions))))
