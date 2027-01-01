export type DeliveryAttempt = { key: string; fingerprint: string }

// A reassigned draft can still be retried with the same key, but a late
// response from the previous editor must not discard its retry information.
export function resumeDraft<T extends { attempt?: DeliveryAttempt }>(drafts: Map<string, T>, scope: string) {
  const draft = drafts.get(scope)
  if (draft?.attempt) drafts.set(scope, { ...draft, attempt: { ...draft.attempt } })
  return draft
}

// Drafts live in AppShell so returning to a route after a lost response can
// safely resend the same request. Never use a different draft's key.
export function startDelivery<T extends { attempt?: DeliveryAttempt }>(
  drafts: Map<string, T>,
  scope: string,
  draft: T,
  fingerprint: string,
  createKey: () => string,
) {
  const previous = drafts.get(scope)?.attempt
  const attempt = {
    key: previous?.fingerprint === fingerprint ? previous.key : createKey(),
    fingerprint,
  }
  drafts.set(scope, { ...draft, attempt })
  return {
    key: attempt.key,
    // A later edit, cancellation or retry supersedes this particular request,
    // even if the server uses the same idempotency key for both attempts.
    current: () => drafts.get(scope)?.attempt === attempt,
  }
}
