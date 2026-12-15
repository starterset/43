# Personalized tours for Armenia and abroad

**Goal.** Help travelers find a curated tour that fits them, adjust it, and reach an agent who already understands their
choices. “Find my tour” is the primary action on the home page when the questionnaire is available. Visitors can also
browse the catalog or request a callback directly.

**Users.** Couples, families, solo travelers, and small groups explore trips. Agency specialists curate them. Editors publish content and tune recommendations. Agents handle inquiries and prepare final quotes. One staff account may hold both roles.

## Features

### Curated catalog

Visitors browse broad destination regions, then countries, then the tours available in each country. Tours can
appear under multiple countries. Show only branches with published tours in the active language. The **All tours**
view and shareable tour detail URLs require publication in the active language and at least one assigned country.

Editors author 12 specialist-selected launch templates spanning Armenia and outbound destinations. Each published tour
explains whom it suits, its pace, signature experience, itinerary, tags, suitable seasons, and indicative whole-package
price in AMD when available. Each detail page offers personalization and a direct inquiry.

Editors can flag tour templates for the homepage across languages. The homepage displays up to six staff picks
that are published in the active language and assigned to a country. Interest filters apply to these picks.
The full catalog link stays available when the featured set is empty.

### Seasonal pricing

The departure date determines the whole-package rate. Editors cannot publish overlapping rates for one template. For a preferred month, show a single price only if one rate covers the entire month. If the price is uncertain, show “Request a quote” and keep the inquiry available.

### Questionnaire

Target a three-minute mobile flow of 6–8 questions. Capture weighted interests, pace, budget band, and group type, plus
one optional geographic preference and dates or a preferred month. Travelers can go back and revise answers before
viewing results. The production questionnaire starts unavailable. It opens when editors build a valid definition
and reopen it. Default questionnaire content exists only as a test fixture. Test the completion-time target with
representative travelers before launch.

### Ranked recommendations · Level A

Show up to three tours published in the selected language with an assigned country. Match the requested geographic
preference against live catalog regions, countries, and subregions. Show reasons tied to the traveler’s answers and an
indicative whole-package price where available. Keep the shortlist private. Individual public tour pages can be shared.
If nothing fits, offer to revise answers or send the preferences to an agent.

### Itinerary adjustments · Level B

Suggest editor-defined activity swaps and optional excursions for the selected template. Swappable activities require
explicit `[[key|label]]` markers. Before submission, show the
revised itinerary, the estimated whole-party total, and the estimated price per person, both in whole AMD. Apply each
signed whole-AMD adjustment once per package. Add all selected adjustments to the base, floor the total at zero once,
then divide by party size and round half up once for the per-person figure. Removing an option restores the itinerary
and prices for the remaining choices. If the base rate is unknown, show “Request a quote” and preserve the choices for a
manual quote.

### Callback request

Accept a catalog country or the predefined “Destination to discuss” option where offered, a date range or
preferred month, 1–999 whole travelers, a name, and one contact method. The general callback offers “Destination
to discuss” even with an empty catalog. Package callbacks require an assigned country. A package with one
assigned country prefills it. A multi-country package limits the choice to its assigned countries.

Offer email, Telegram username or international phone number, WhatsApp, and international phone. Validate and
retain only the selected contact. Require a username or phone subtype for Telegram and an initially unchecked
consent box for follow-up through the selected channel.

### Inquiry snapshot

An inquiry from results preserves the profile, ranked tours, localized match reasons, and displayed base prices. Agents
see the final itinerary, selected swaps and extras with their displayed labels and deltas, and both adjusted price
figures or the quote request exactly as the traveler saw them. A zero-match referral preserves the profile and empty
shortlist. Immutable v5 snapshots freeze canonical destination identity and its localized display name. Direct
inquiries work without a questionnaire. Agents can read committed v5 snapshots after editorial changes.

### Staff workspace

A designated agency operator uses a restricted command to create or disable staff accounts, assign roles, and reset passwords. Staff sign in to a shared landing page. An account with both roles can use all editor and agent functions.

Editors manage tours, translations, tags, questions, scoring weights, prices, itinerary options, and public content.
They also manage translated region and country names, upload destination covers, and assign tours to countries.
Draft tours may be unassigned. Require a country when publishing or saving edits to a published tour. Show tag
names and types separately, with tags grouped by type in the tour editor. Production ships without default tours,
editorial tags, or questionnaire content.

Record the creating staff account on new tours, destinations, services, and articles. Any enabled editor can
confirm deletion of eligible content, unused tags, and questionnaire definitions. Withdraw tours and services
while inquiries reference them. Questionnaire deletion preserves measured journeys and inquiry attribution.
The questionnaire may be unavailable during rebuilding.

Support formatted copy for blog bodies, tour long-form fields, and service summary, description, and call to
action. Sanitize the allowed formatting on save and display.

Agents can claim an inquiry, review its snapshot, mark it contacted, and close it as booked or declined. The
assigned agent verifies availability and supplier rates, prepares the final itinerary and quote manually, and
follows up through the chosen channel.

### Lead notification

A successful submission appears immediately in the agent queue. Email the shared inbox an authenticated admin link. Failed email delivery retries independently. Repeated submission of the same form creates one inquiry.

### Services

Publish localized descriptions of visa assistance, guided tours, and personalized roadmaps. Each service page offers a relevant next action.

### Blog

Visitors can browse published posts and open a localized article. Editors can draft, publish, and withdraw each translation independently.

### About us

Explain who curates the tours and how the agency selects and adapts them. Editors can update the localized page.

### Contacts

Publish agency contact details and a direct inquiry link. Visitors can reach the agency without completing the questionnaire.

### Site navigation

The shared sticky header links the agency icon and localized wordmark to Home. Its navigation links to the
homepage matcher, featured tours, How It Works, Services, and Blog sections. Tours, Services, and Blog offer
links to their full pages. The header also provides language selection, a direct questionnaire action, and
a callback action that uses a labeled phone icon on narrow screens.

The footer links the live public sections, including About and Contacts where published in the active
language. It includes the staff login or signed-in workspace and Direct Desk callback access. List Privacy,
Cookie Policy, FAQ, and The Team as coming-soon notes. The footer meets the viewport bottom on short pages
and follows the content on long pages.

## Languages and privacy

Default to Armenian and support English and Russian. Publish translations independently and show only published content in the active language. Record consent time and notice version. Exclude marketing use. Delete closed inquiries, contacts, and snapshots after 90 days. Host the application, database, and backups in Armenia.

## Success measure

Group completed questionnaires by their first completion timestamp. Divide completions with at least one attributed
inquiry by all completions in the same cohort, including zero-match completions. Several inquiries from one completion
count as one conversion in that original cohort. Direct inquiries are excluded. Also track starts, completion rate,
zero-match rate, and booked outcomes using the same completion identifier for attribution.

## Non-goals

Automatic itinerary composition, live supplier availability, online checkout, automated final quotes, public shortlist links, and marketing outreach.
