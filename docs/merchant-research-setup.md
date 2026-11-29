# FinTrack 1.4: Smart merchant research

## Setup (optional; offline classification works without setup)

1. Create free API keys at https://console.groq.com/keys and https://app.tavily.com/.
2. Create a Cloudflare Worker in https://dash.cloudflare.com/ and deploy merchant-research-worker.js as an ES module.
3. Add three **secrets** in the Worker's settings: GROQ_API_KEY, TAVILY_API_KEY, and APP_TOKEN (a long random secret unique to this Worker). Redeploy if required.
4. In FinTrack > Settings > Smart merchant research, enter the HTTPS Worker URL and APP_TOKEN, enable research, and use Test online research.
5. Keep the services on their free plans and disable paid overages if available. Tavily basic search uses one credit per new search. The app does not guarantee free usage if provider limits or pricing change.

## How it works
Local categories and user-confirmed rules take precedence. Unknown, business-like merchant descriptors are checked against a 30-day encrypted exact-name cache. Cache misses use Tavily basic search and Groq openai/gpt-oss-120b; supporting URLs are saved in the transaction note. Low-confidence, unsupported, personal or ambiguous recipients remain for manual review. Transfers and reloads are not researched. The business-name filter is intentionally conservative: unfamiliar brands without a business marker may require manual categorization. No amount, raw notification, full OCR text, account number or OTP is sent. Receipt OCR and parsing remain local. The old Gemini network fallback was removed.

Only enable research after configuring a Worker you trust. The provider sees the filtered merchant name; the heuristic cannot guarantee every business-like name is non-personal. Never commit provider keys, access tokens, or signing credentials. Use your own per-user access token; do not publish a shared token. Cached results and local category rules can be reset in Settings. No live provider integration test is possible without configured credentials.
