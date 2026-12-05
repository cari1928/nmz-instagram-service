# ticket-7-1 FE skeleton

**Epic:** E7 FE Foundation · **Depends on:** none (can start at any time, the backend is not needed) · **Next:** ticket-7-2 API client and auth state

## Goal
A running React + TypeScript app in `instagram-ui/` with routing, a basic layout and a navigation bar, and placeholder pages for every screen the later FE tickets will fill in. No backend calls yet.

## Scope
### Project setup
- Vite + React + TypeScript in `instagram-ui/` (the folder already exists at the project root; it is not a Maven module).
- npm as the package manager; a Node version pinned in `package.json` (`engines`) and an `.nvmrc`, using the current LTS at the time of implementing.
- TypeScript in strict mode; the lint script from the Vite template.
- Dev server on port **5173** (Vite's default, set explicitly in `vite.config.ts`). This port is also the origin allowed by the bucket CORS rule from ticket-3-1 and by the backend CORS config planned in ticket-7-2, so it is not to be changed lightly.
- Dependencies: React, React DOM, `react-router` only (decision #17: no UI library, no state library, no CSS framework).
- `.gitignore` entries for `node_modules` and `dist`.

### Routing and layout
- Declarative routing with one router at the top (`BrowserRouter`-style; no data routers or loaders).
- Routes, each rendering a placeholder page with its title:

| Path | Page | Filled in by |
|------|------|--------------|
| `/login` | `LoginPage` | ticket-8-1 |
| `/register` | `RegisterPage` | ticket-8-1 |
| `/` | `FeedPage` | ticket-9-2 |
| `/new` | `NewPostPage` | ticket-9-1 |
| `/users/:userId` | `ProfilePage` | ticket-8-2 |
| `*` | `NotFoundPage` | this ticket |

- `Layout` with the navigation bar and a content area, used by the app pages (`/`, `/new`, `/users/:userId`). `/login` and `/register` render without the nav bar.
- Nav bar: **Feed** (`/`), **New post** (`/new`), **Profile** (links to `/users/me` for now; ticket-8-2 decides how "me" resolves), **Logout**. Logout is only a placeholder button here; ticket-7-2 wires it.
- No route guard yet: every page is reachable without logging in until ticket-7-2.

### Styling
- One plain CSS file (`src/styles/index.css`): a readable base (font, spacing, max content width, nav bar layout, active link style). No design polish.

### Folder layout
```
instagram-ui/
  index.html
  package.json, tsconfig*.json, vite.config.ts, .nvmrc, .gitignore
  src/
    main.tsx            (renders App)
    App.tsx             (router and routes)
    components/         Layout.tsx, NavBar.tsx
    pages/              LoginPage, RegisterPage, FeedPage, NewPostPage, ProfilePage, NotFoundPage
    styles/index.css
    api/                (empty, ticket-7-2)
    auth/               (empty, ticket-7-2)
```

## Out of scope
- API client, JWT handling, login state, route guards, redirect on `401` (ticket-7-2).
- Dev proxy to the backend and backend CORS (ticket-7-2).
- Real content for any page (E8, E9).
- Automated FE tests, formatting tools beyond the template lint, design polish.

## Tasks
1. Scaffold the Vite React TypeScript project in `instagram-ui/` and strip the template demo content.
2. Pin the Node version and set the dev server port.
3. Add `react-router` and the route table with the placeholder pages and `NotFoundPage`.
4. Build `Layout` and `NavBar`, and the base CSS.
5. Add `.gitignore` entries and a short README section (install, run, build).

## Acceptance criteria
Checked by hand:
- `npm install` then `npm run dev` serves the app at `http://localhost:5173` with the backend stopped.
- `npm run build` finishes with no TypeScript errors, and `npm run lint` passes.
- Each route in the table shows its placeholder page; the nav bar appears on `/`, `/new` and `/users/:userId` but not on `/login` and `/register`.
- Clicking the nav links changes the page without a full reload and highlights the active link; the browser back button works.
- An unknown path such as `/nope` shows the not-found page.
- Reloading the browser on `/new` or `/users/abc` (a deep link) still renders the right page in the dev server.
- The browser console shows no errors or warnings.

## Definition of done
- Meets the acceptance criteria and was checked by hand.
- No automated tests are required for FE tickets (see the definition of done in [epics.md](../../epics.md#epic-map)).

## Things to be aware of
- **The port is shared configuration:** 5173 appears in the bucket CORS rule (ticket-3-1) and will appear in the backend CORS config (ticket-7-2). Changing the port means changing all three.
- **Node and Vite versions move quickly:** pin what you install and write the versions in the README, so a later `npm install` on another machine behaves the same.
- **React StrictMode runs effects twice in development:** harmless for this ticket, but it matters for the fetches in ticket-7-2 and the pages after it.
- **`/users/me` is a placeholder link,** not a real route target; ticket-8-2 decides whether "me" is resolved through `GET /v1/users/me` or by user id.
- **The nav bar shows Logout and every link even when logged out** until ticket-7-2 adds auth state and route guards.
- **`instagram-ui/` is separate from the Maven build:** `mvn verify` does not build or test it, and `npm` commands are run from inside that folder.
- **The project folder is not a git repository** at the moment, so `.gitignore` takes effect only once it is.

## Implementation notes (in progress)
- **Scaffold:** `npm create vite@latest . -- --template react-ts` in `instagram-ui/`, then the demo content (assets, `App.css`, `index.css`, `icons.svg`) was removed. Versions installed: React 19.3.1, react-router 8.5.3, Vite 8.4.1, TypeScript 7.0.2, Oxlint 1.96.0 (the template's lint tool, not ESLint). They are listed in the README.
- **Node:** v24 is the current LTS line; `.nvmrc` contains `24` and `engines` is `>=24`.
- **Strict TypeScript:** the template's `tsconfig.app.json` did not enable it, so `"strict": true` was added.
- **Port:** `server.port: 5173` and `strictPort: true` in `vite.config.ts`, so Vite fails instead of silently moving to another port (which would break the CORS origin).
- **Routing:** `BrowserRouter` and `Routes` in `App.tsx`. `Layout` (nav bar plus `<Outlet />`) wraps `/`, `/new` and `/users/:userId`; `/login` and `/register` render without it. `NotFoundPage` (`*`) also renders without the nav bar, since the ticket lists the layout pages explicitly.
- **Nav bar:** `NavLink`s for Feed (`end`, so it is not active on every path), New post and Profile (`/users/me`), plus a Logout button that does nothing yet. `ProfilePage` reads `userId` with `useParams` so the placeholder shows which id it got.
- **Empty folders:** `src/api` and `src/auth` hold a `.gitkeep` each, until ticket-7-2.
- **Not done:** no `.gitignore` change was needed (the template one already ignores `node_modules` and `dist`).

### Verified by hand (dev server at `http://localhost:5173`, backend stopped, headless Chrome driven over the DevTools protocol)
- `npm run build` finishes without TypeScript errors and `npm run lint` passes (exit 0).
- Each route showed its placeholder: `/` Feed, `/login` Login, `/register` Register, `/new` New post, `/users/abc` Profile with "User: abc", `/users/me`, and `/nope` Page not found. The nav bar was present on `/`, `/new` and `/users/*`, and absent on `/login`, `/register` and `/nope`.
- Loading `/new` and `/users/abc` directly (deep links) rendered the right page.
- Clicking the nav links changed the page without a reload (a `window` marker survived) and the clicked link got the `active` class; the browser back action returned to `/new`.
- The console had no errors or warnings, only Vite's "connecting/connected" and React's DevTools hint.
- I did not look at the page visually (no screenshot); styling was checked only through the `active` class and the DOM.
