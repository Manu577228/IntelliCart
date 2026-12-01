# Account-authorized Swiggy read evidence

On 1 December 2026 in Asia/Kolkata, the account owner signed in to Swiggy in the IntelliCart localhost browser and used the read-only Instamart integration. IntelliCart's redacted adapter logs recorded these successful tool responses.

| Local time | Documented tool | Result |
| --- | --- | --- |
| 11:41:18 | `get_addresses` | Account-authenticated address lookup succeeded. |
| 11:41:50 | `search_products` | Account-authenticated product search succeeded. |
| 11:42:05 | `get_cart` | Account-authenticated cart inspection succeeded. |

The record omits identifiers, query contents, addresses, prices, cart contents, OAuth tokens and correlation IDs. No place-order, payment or cart mutation request ran. Food, Dineout and Scenes are covered by contract fixtures. [Swiggy capability research](../research/SWIGGY_MCP_CAPABILITIES.md) · [Instamart tool reference](https://mcp.swiggy.com/builders/docs/reference/instamart/).
