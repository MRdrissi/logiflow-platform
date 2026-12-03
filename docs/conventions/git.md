# Git Conventions

## Branches

- `main`: stable versions.
- `develop`: integration of completed epics.
- `epic/xx-description`: epic development.
- `subtask/xx-xx-xx-description`: optional temporary branch.

No dedicated branches for user stories.

Temporary subtask branches must be merged into
their epic branch once completed.

## Commits

One commit per completed subtask.

Format:

type(st-xx-xx-xx): description

Examples:

feat(st-01-01-03): initialize Spring Boot service
fix(st-01-01-06): fix Docker configuration
docs(st-01-01-07): document startup commands

## Integration

- Pull the latest changes before starting work.
- Push completed subtasks to avoid blocking collaborators.
- Merge completed epics into develop after validation.
- Merge stable releases into main.
- Never commit secrets or credentials.
