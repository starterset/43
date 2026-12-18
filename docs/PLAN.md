# Delivery status

| Slice                                                              | State                                                                                 |
|--------------------------------------------------------------------|---------------------------------------------------------------------------------------|
| 1. Foundation                                                      | Merged                                                                                |
| 2. Callback submission, notification, agent handling and retention | Merged                                                                                |
| 3. Tour catalog                                                    | Merged. Dedicated exact-date-gap and server-time-zone regression coverage unverified. |
| 4. Admin for tours and tags                                        | Merged                                                                                |
| 5. Questionnaire and recommendations                               | Merged                                                                                |
| 6. Result page to inquiry                                          | Merged                                                                                |
| 7. Services                                                        | Merged                                                                                |
| 8. Blog                                                            | Merged                                                                                |
| 9. About and Contacts                                              | Merged                                                                                |
| Admin and callback increments 1–10                                 | Merged                                                                                |
| [Frontend redesign](frontend/README.md)                            | Active                                                                                |

## Proposed work

[Cover and inline images for articles, services and tours](media-images-plan.md) awaits approval.

## Launch verification

Complete the [frontend acceptance checks](frontend/README.md#acceptance) in slice order. Use the [contract](CONTRACT.md)
for existing behavior and recorded frontend test failures.

Review all 12 tours with agency specialists. Exercise one direct request and one personalized request through agent
follow-up. Verify metric counts, retention cleanup, notification retries and backup restoration in the selected
Armenia-hosted environment.
