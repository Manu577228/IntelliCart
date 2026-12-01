# Algorithms

All prices, fees, discounts and shares travel through the application as integer paise. Quantities use integral grams, millilitres or counts. Equal units must match the ingredient key before quantities can offset one another.

## Pack selection and budget

For an ingredient whose shortage is `Q`, evaluate totals from zero to `Q + maxPackSize - 1`. For every candidate total and compatible pack, extend the cheapest reachable predecessor. Reconstruct the minimum-cost feasible total. A nonnegative-price optimum cannot require overbuy at least as large as its final pack because dropping that pack preserves coverage. Ties select less overbuy, with stable catalog order resolving unit-level ties. With `P` pack variants and an array of length `L`, cost is `O(P × L)` time and `O(L + P)` space. This is exact for the fixed catalog and unlimited repeated pack choices of one ingredient.

The cross-ingredient allocator uses a stable mandatory-first scan and carries surplus between matching requirements. It reports unfulfilled needs and keeps within the given pack budget. This is a priority heuristic for constrained lists. Bounded knapsack and constraint solvers make sense once the catalog provides verified stock counts and explicit preference weights. A cheapest-per-unit greedy fill can lose to mixed packs. The server prices manually chosen selections against the synthetic catalog during quote creation and includes the delivery fee in the cart constraint.

## Meal planning

Filter finite recipe candidates by diet, preparation time, and curated allergen flags. Sort pantry lots by expiry, simulate earliest eligible depletion for each candidate, and accumulate shortfalls. Select a candidate within the requested ceiling using repetition count, expiring ingredient use, estimated price and prep time. Return a partial plan when no next candidate fits. This makes a feasible day-by-day plan. An exhaustive or constraint-solver variant could search the full week when optimality matters.

For `D` days, `R` eligible recipes, at most `I` ingredients per recipe, `S` pantry lots, and `C` the aggregate pack-pricing cost per candidate, the time bound is `O(S log S + D × R × (I × S + C))`. Working memory includes copied inventory and shortage maps plus the pricing arrays. The planner uses an inventory snapshot. It does not consume stock. Curated allergen flags support exclusions but cannot certify label accuracy or cross-contact.

## Pantry, notification and replenishment

Expiry uses sorted dated lots in the demo, with a null expiry placed last. Persisted pantry tables include an expiry index for range queries. Consumption comes from sample activity plus recorded deductions. A daily estimate uses a bounded observation window and discloses its sample count and confidence. Sparse samples give limited confidence, and the prototype makes no claim about seasonal accuracy. The forecast scans at most 250 movement records and counts distinct observation days so multiple adjustments on one day do not inflate confidence.

## Expense settlement

Allocate the total proportionally in integer paise, then distribute the remaining paise by largest fractional remainder with a stable tie break. Compute each participant’s net balance. Match opposing balances with two max-priority queues, clearing at least one balance per transfer. Remainder ranking and settlement each cost `O(N log N)` time and `O(N)` space. A nonempty balanced group requires at most `N - 1` transfers with this method. The transfers preserve the net value owed by each participant. Minimum-transfer optimality is outside its contract.

## Transaction workflow

A synchronized demo state machine validates quote version, explicit approval, expiry, and a client-generated operation key before producing a simulated receipt. Replaying that operation key for that quote returns the same result. Current in-process receipt lookups are constant time on average. A real purchase integration requires a durable transaction record and a reconciliation path for unknown outcomes. Backoff for the read-only integration relies on normalized upstream failures and provider retry windows.

The tests exercise integer boundaries, pack combinations, dietary filters, stock subtraction, weight rounding, state transitions, session isolation, and concurrent duplicate operations. [Verification](../testing/VERIFICATION.md).
