# Relay engineering expectations

Before editing, identify affected API routes, persisted fields, consumers and rollback behavior. Ask for clarification when security policy or lifetime is unspecified. Use synthetic HTTPS examples. Keep customer data, credentials and production traces out of prompts.

Write a failing regression test before changing behavior. Check impact on existing links, deadline equality, host lookalikes, retries and duplicate click events. Preserve the independent design and release gates. Never execute model-provided shell commands or arbitrary source. Keep the renderer and approved grammar in sync. Run Maven verification and report skipped integrations explicitly. Ask a separate reviewer to inspect the diff, checks, risks and rollback plan.
