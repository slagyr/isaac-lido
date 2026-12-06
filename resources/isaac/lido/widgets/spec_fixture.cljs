(ns marigold.beacon-widget
  (:require [isaac.lido.ui.widgets :as widgets]))

(widgets/register! :marigold/beacon
  {:title  "Beacon"
   :render (fn [_] [:p "Lit"])})
