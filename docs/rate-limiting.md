# Rate Limiting & Proxy IP Configuration

All authentication, invite, and join-code rate limits are stored in **Redis** using an atomic Lua script (`INCR` + `PEXPIRE` on first hit) so every counter expires automatically and concurrent requests cannot bypass limits. If Redis is unavailable, affected endpoints **fail closed** with `503 Service Unavailable`.

## Configured Limits (default 15-minute window)

| Endpoint | Limit Key | Default | Notes |
| --- | --- | --- | --- |
| `POST /api/auth/login` | IP | 20 / 15 min | Not cleared on login success |
| `POST /api/auth/login` | IP + email | 10 / 15 min | Cleared on successful login |
| `POST /api/auth/login` | Email (all IPs) | 50 / 15 min | Not cleared on login success; prevents distributed guessing |
| `POST /api/auth/register` | IP / email | 10 / 5 per 15 min | Generic `429` message |
| `POST /api/auth/resend-verification` | IP / email | 10 / 3 per 15 min | Applied before checking account existence |
| `POST /api/auth/login/2fa` | IP / challenge | 15 / 10 per 15 min | Challenge counter cleared on success; DB 2FA lockout (10 fails / 15 min per account) remains active |
| Project invites | sender / project / recipient | 10 / 20 / 3 per 15 min | Recipient email is SHA-256 hashed in Redis keys |
| Join requests | user | 5 / 15 min | Prevents join code guessing |

All IP addresses, emails, and challenge tokens are SHA-256 hashed before being used in Redis keys. Raw passwords, tokens, codes, and emails are never logged or stored in Redis keys.

## Local Development (Vite Proxy)

In local development, the frontend calls `/api` through the **Vite dev proxy** to `http://127.0.0.1:8080`. Because the proxy opens the TCP connection to Spring Boot from localhost, **every request arrives with the same `remoteAddr` (`127.0.0.1`)**.

The backend intentionally **does not trust `X-Forwarded-For`** from untrusted clients, because clients can spoof that header to bypass IP-based rate limits.

## Production Deployment

When deploying behind a trusted reverse proxy (e.g., Nginx, Caddy, Cloudflare, or a load balancer):

1. Keep Spring Boot bound to a private interface (not directly reachable from the public internet) so clients cannot bypass the proxy and spoof `X-Forwarded-For`.
2. Configure your reverse proxy to overwrite/append the real client IP in `X-Forwarded-For` and `X-Forwarded-Proto`.
3. Configure Spring Boot to process forwarded headers only from your trusted proxy IP range:
   - `server.forward-headers-strategy=native` (Tomcat `RemoteIpValve`)
   - `server.tomcat.remoteip.internal-proxies=<your-trusted-proxy-regex>` (never trust arbitrary public IPs)
   - `server.tomcat.remoteip.remote-ip-header=x-forwarded-for`
4. Set `REFRESH_COOKIE_SECURE=true` so refresh and CSRF cookies require HTTPS.
