# Smart Queue documentation

Start here. Each file covers one subject and can be read on its own.

| Document | What it answers | Best for |
|---|---|---|
| [Installation](installation.md) | How do I run it on Windows, macOS or Linux, with H2, PostgreSQL or Docker? What if it does not start? | Everyone, first |
| [User guide](user-guide.md) | How do customers, staff and admins use each screen? (with screenshots) | Users, demo |
| [Architecture](architecture.md) | Which parts exist, how do they talk to each other, what happens on "Get token" and "Call next"? | Report, developers |
| [Queue rules](queue-rules.md) | Who is called next? When are tokens refused, expired or re-queued? Which notifications are sent? | Report, viva |
| [Waiting-time prediction](waiting-time-prediction.md) | How do the formula and the ML model work, with worked examples? How accurate are they? | Report, viva |
| [Database](database.md) | Tables, columns, relationships, how upgrades work | Report, developers |
| [API reference](api-reference.md) | Every REST endpoint, WebSocket topic and ML endpoint, with examples | Developers |
| [Configuration and security](configuration-and-security.md) | All settings, how access is controlled, what to change before real use | Developers |
| [Testing](testing.md) | What is tested, how to run it, what is *not* tested | Report, developers |
| [Demo and viva guide](demo-and-viva.md) | A 7-minute demo script and likely questions with answers | Presentation day |

The project overview is in the [main README](../README.md).
