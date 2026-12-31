# Alias to start Claude Code with Remote Control, named after the current project.
alias claudeR='claude --remote-control "$(basename "$(git rev-parse --show-toplevel 2>/dev/null || pwd)")"'
