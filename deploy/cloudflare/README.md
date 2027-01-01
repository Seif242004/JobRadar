# The website's calls through Cloudflare

Since 29 December 2026 connections from Egypt to `onrender.com` fail, Render's dashboard included, while the
server answers everyone else. This folder holds a small Cloudflare Worker that answers under its own
`workers.dev` address and passes the website's API calls on to the server on Render. The server needs no change
and no deploy for it.

```
phone in Egypt  →  Cloudflare Worker  →  the API on Render
```

- **It reaches one server only**, the one named in `wrangler.jsonc`, and lets through `/api/` and the health check.
- **It keeps nothing.** Answers are passed on as they arrive, never cached, and its logs are off.
- **Sign-in, permissions and limits stay in the server.** The Worker adds no key and knows no secret.
- **Merging this changes nothing by itself.** The site uses the Worker once the `API_PROXY_URL` variable names it.

## Setup, from a phone

Safari is enough. If a page looks cut off, tap **aA > Request Desktop Website**.

1. Merge the pull request that adds this folder.
2. Make a free account at `dash.cloudflare.com/sign-up` and confirm the e-mail. It needs no card.
3. In Cloudflare, open **Workers & Pages**, tap **Create application** and pick **GitHub**. Allow access to
   the `JobRadar` repository only, then pick it.
4. Keep the name `jobradar`, leave the build command empty, and set **Root directory** to `deploy/cloudflare`
   (it may sit under **Advanced settings**). Tap **Save and Deploy**.
5. When it is done, open the address it shows, like `https://jobradar.something.workers.dev`, on mobile data and
   on Wi-Fi. **It works** means this phone reaches the server through it. If the page doesn't open, stop here: the
   site still works as before, and this way doesn't help on that network.
6. On GitHub, in the repository: **Settings > Secrets and variables > Actions > Variables > New repository
   variable**. Name `API_PROXY_URL`, value that address.
7. **Actions > pages > Run workflow**. It first asks the Worker for an answer, and publishes the site only if it
   gets one. Then close JobRadar fully and open it again.

The part before `.workers.dev` is public. Cloudflare picks it for the account; **Workers & Pages > Your
subdomain > Change** changes it. Do that before step 6, since it changes the address.

## Going back

Delete the `API_PROXY_URL` variable and run the **pages** workflow once. The site then calls Render directly again.

## Good to know

- **Free plan:** 100,000 requests a day for the account, counted from midnight UTC, and 10 ms of CPU a request,
  waiting not included ([limits](https://developers.cloudflare.com/workers/platform/limits/)). Past that,
  Cloudflare answers with an error until the next day; nothing is charged. A live notification stream is one request.
- **A starting server** still answers with its "starting" message, and the site waits through it as before.
- **Everyone may share one address in the server's eyes**, because the calls come from Cloudflare. Signed-in
  limits count per account and don't change. Sign-in limits count per address too: 50 wrong passwords in 15
  minutes from all visitors together would pause signing in for 15 minutes. Passing the visitor's own address on
  safely needs a change in the server, so that it believes the Worker and nobody else.
- **What still needs Render itself** isn't helped: its dashboard, and so a manual deploy.
- **Google sign-in for Gmail alerts** comes back to the address in `GOOGLE_REDIRECT_URI` on Render. If that is the
  `onrender.com` one, connecting Gmail needs it changed to the Worker's, here and in Google's console.
- Each merge to `main` builds the Worker again. To build it only when this folder changes, set the build watch
  path `deploy/cloudflare/*` in the Worker's build settings.

## Checking a change

```
node --test worker.test.mjs choose-address.test.mjs
npx wrangler dev --var SERVER:http://localhost:8080 --var SITE:http://localhost:5173
```
