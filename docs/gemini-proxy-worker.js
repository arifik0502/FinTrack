// Free Cloudflare Worker that holds your Gemini key so the app never contains it.
// Deploy: dash.cloudflare.com -> Workers -> Create -> paste this file.
// Settings -> Variables and Secrets: add secrets GEMINI_API_KEY and APP_TOKEN (any long random string).
// In the app: Settings -> AI -> Proxy URL = your worker URL, Proxy token = APP_TOKEN.
function same(a, b) {
  if (a.length !== b.length) return false;
  let r = 0;
  for (let i = 0; i < a.length; i++) r |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return r === 0;
}
export default {
  async fetch(req, env) {
    if (req.method !== "POST") return new Response("Method not allowed", { status: 405 });
    if (!env.APP_TOKEN || !env.GEMINI_API_KEY || !same(req.headers.get("x-app-token") || "", env.APP_TOKEN)) return new Response("Unauthorized", { status: 401 });
    const model = (new URL(req.url).searchParams.get("model") || "gemini-flash-latest").replace(/[^a-zA-Z0-9._-]/g, "");
    const body = await req.text();
    if (body.length > 20000) return new Response("Too large", { status: 413 });
    const r = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent`, {
      method: "POST",
      headers: { "Content-Type": "application/json", "x-goog-api-key": env.GEMINI_API_KEY },
      body,
    });
    return new Response(r.body, { status: r.status, headers: { "Content-Type": "application/json" } });
  },
};
