#!/bin/sh
# Runs on the host (initializeCommand), before the container is created.
# devcontainer.json has no optional mounts: each mount points to .siblings/<repo>,
# which is a link to the repository if it exists, or an empty directory otherwise.
set -eu

script_dir=$(cd "$(dirname "$0")" && pwd)
env_file="$script_dir/.env"
links_dir="$script_dir/.siblings"

dev_dir=""
if [ -f "$env_file" ]; then
    # The file is parsed, not sourced, so that nothing in it is executed.
    dev_dir=$(sed -n 's/^ODJ_DEV_DIR=//p' "$env_file" | tail -n 1 | tr -d '\r' | sed 's/^"\(.*\)"$/\1/')
fi
# Default: the parent directory of this repository.
dev_dir=${dev_dir:-$(cd "$script_dir/../.." && pwd)}

mkdir -p "$links_dir"
for repo in OpenDataJungle-Commons OpenDataJungle-Conversation-Api OpenDataJungle-Reference-Data-Api; do
    link="$links_dir/$repo"
    if [ -L "$link" ]; then
        rm "$link"
    elif [ -d "$link" ]; then
        rmdir "$link"
    fi
    if [ -d "$dev_dir/$repo" ]; then
        ln -s "$dev_dir/$repo" "$link"
    else
        mkdir "$link"
        echo "link-siblings: $dev_dir/$repo not found, mounting an empty directory" >&2
    fi
done
