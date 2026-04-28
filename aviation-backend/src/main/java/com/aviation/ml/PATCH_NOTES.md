// ══════════════════════════════════════════════════════════
// PATCH NOTE FOR RouteClusteringModel.java
// ══════════════════════════════════════════════════════════
//
// The field `private boolean trained` already exists.
// Add @Getter on the class OR add this method manually:
//
//   public boolean isTrained() { return trained; }
//
// The @Getter annotation from Lombok on the CLASS level
// generates getters for ALL fields. Since `trained` is a
// boolean, Lombok generates `isTrained()` automatically.
//
// ─── CHANGE in RouteClusteringModel.java ───────────────
// Line 1 of the class declaration, change:
//
//   @Getter          ← already on clusterLabels field
//
// Add class-level @Getter OR add the method explicitly.
// The safest option: add this method after the `trained` field:
//
//   private boolean trained = false;
//   public boolean isTrained() { return trained; }    ← ADD THIS
//
// ═══════════════════════════════════════════════════════
