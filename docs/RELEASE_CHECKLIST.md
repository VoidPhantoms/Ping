# Ping release checklist

- [ ] Supabase project is provisioned and the SQL migration ran without errors.
- [ ] Email provider and confirmation settings are reviewed.
- [ ] GitHub Actions secrets contain only the Project URL and publishable key.
- [ ] `Ping Android build` passes and the debug APK installs on a real device.
- [ ] Two independently registered accounts can find each other and exchange text messages.
- [ ] Group creation, image messages, delete, block and typing are tested.
- [ ] Test network loss, airplane mode, expired sessions, process death and low-memory behavior.
- [ ] Privacy policy, terms, support contact, abuse/report handling and deletion/export are implemented before public distribution.
- [ ] E2EE, background push, offline outbox, threat model and independent security review are completed before making stronger privacy/security claims.
