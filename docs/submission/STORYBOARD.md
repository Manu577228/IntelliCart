# Product demo storyboard

Use a fresh local build and fictional household, email addresses and spending records. Keep the prototype and synthetic checkout labels visible. The recorded app should make clear when it displays manually recorded spending, a simulated order or an account-authorized provider result.

| Time | Visual | Voiceover |
| --- | --- | --- |
| 0:00–0:10 | Open the landing page and enter the synthetic demo. | Planning dinner starts with three questions. What is in the pantry, what can we cook and what will it cost? IntelliCart brings these decisions together. |
| 0:10–0:27 | Open a local account with a fictional household. Add a pantry item. Sign out and back in with the recording paused at credentials, then show that the pantry item survives. | The signed-in workspace saves pantry quantities, preferences, plans and receipts in PostgreSQL. Each request checks access to the active household. |
| 0:27–0:50 | Generate a vegetarian meal plan. Open missing ingredients, pack choices and the spending estimate. | The plan uses pantry stock before adding groceries. Pack selection and budgets use integer paise, so the amounts can be checked against the quote. |
| 0:50–1:10 | Review the quote, approve once, then simulate checkout. Show the receipt and spending chart. | Approval applies to this exact quote. Changes require fresh approval. Here the app creates a synthetic receipt without contacting a merchant or charging anyone. |
| 1:10–1:32 | Show an already accepted household invitation with two fixture members. Split a recorded bill with item quantities, a delivery charge and a discount. | Household members can collaborate, document costs and see who owes whom. Invitations and shared expense data stay within the household. |
| 1:32–1:55 | Open Integrations and show the local connector boundary. Use the connector screen and cite the redacted Instamart verification in the submission notes. | IntelliCart can read Food and Instamart discovery and carts, Dineout availability and Scenes show schedules under account-owner consent. This release keeps the provider connector read-only. |

Keep passwords, invitation codes, consent screens, OTPs, saved addresses, real cart line items and provider identifiers out of the recording. Record the connector settings with live discovery disabled. The submission notes separately document account-authorized Instamart reads and fixture coverage for Food, Dineout and Scenes. [Submission checklist](SUBMISSION_CHECKLIST.md) · [Provider verification](../research/SWIGGY_MCP_CAPABILITIES.md#local-authenticated-verification).
