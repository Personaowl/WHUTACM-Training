#!/bin/bash
# Integration test with a throwaway Git remote, real files/rsync and fake services.
# Run unprivileged on Linux. No production paths, daemon, credentials or network needed.
set -euo pipefail
(( EUID != 0 )) || { echo "Run as an unprivileged user" >&2; exit 2; }
self=$(realpath "$0")
source "$(dirname "$self")/deploy-whut-acm"

if [[ ${1:-} == child ]]; then
    shift
    root=$1
    shift
    repo=$root/server state=$root/state archives=$root/backups lock=$root/lock
    jar=$root/live.jar web=$root/web dropin=$root/docker.conf launcher=/bin/true
    mark() { echo "$1" >> "$root/events"; }
    nginx() { :; }
    sleep() { :; }
    db_backup() { mark database; }
    install_jar() { cp "$1" "$jar"; }
    mvn() {
        mark maven
        [[ ! -f $root/build-error ]] || return 1
        mkdir -p target
        cp app target/training-backend-test.jar
    }
    npm() {
        if [[ $1 == run ]]; then
            mark vite
            mkdir -p dist
            cp page dist/index.html
        fi
    }
    systemctl() {
        if [[ $1 == restart ]]; then
            mark restart
            [[ ! -e $root/restart-error && $(<"$jar") != bad ]] || return 1
        fi
    }
    docker() {
        case $1 in
            inspect) echo 'whut-acm healthy' ;;
            exec) sha256sum "$jar" ;;
            *) return 1 ;;
        esac
    }
    curl() { echo '{"status":"UP","database":"UP"}'; }
    rsync() {
        if [[ -e $root/web-error && $* == *frontend/dist/* ]]; then
            echo broken > "$web/index.html"
            return 1
        fi
        command rsync "$@"
    }
    release "$@"
    exit
fi

root=$(mktemp -d /tmp/whut-deploy-test.XXXXXXXX)
trap 'if [[ $root == /tmp/whut-deploy-test.???????? ]]; then rm -rf -- "$root"; fi' EXIT
export GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL=/dev/null
git init -q -b mty-dev "$root/origin"
cd "$root/origin"
git config user.email test@example.invalid
git config user.name Test
mkdir backend frontend "$root/web"
echo a > backend/app
echo a > frontend/page
printf '%s\n' backend/target/ frontend/dist/ > .gitignore
commit() { git add .; git commit -qm change; }
commit
git clone -q "$root/origin" "$root/server"
echo old > "$root/live.jar"
echo old > "$root/web/index.html"
touch "$root/docker.conf"
run() {
    : > "$root/events"
    bash "$self" child "$root" "$@"
}
events() { [[ $(paste -sd, "$root/events") == "$1" ]] || { cat "$root/events"; exit 1; }; }
failure() {
    if run; then echo "Unexpected success"; exit 1; fi
    tail -1 "$root/state/history.log" | grep -q "result=$1 "
}

run
events maven,vite,database,restart
run
events ''
echo note > README.md
commit
run
events ''
echo b > frontend/page
commit
run --plan
events ''
[[ $(<"$root/web/index.html") == a ]]
run
events vite
[[ $(<"$root/web/index.html") == b ]]
echo c > backend/app
commit
touch "$root/build-error"
failure failed
events maven
mv "$root/build-error" "$root/build-fixed"
run
events maven,database,restart
[[ $(<"$root/live.jar") == c ]]
echo bad > backend/app
commit
failure rolled-back
events maven,database,restart,restart
[[ $(<"$root/live.jar") == c ]]
echo d > backend/app
echo d > frontend/page
commit
touch "$root/web-error"
failure rolled-back
events maven,vite,database,restart,restart
[[ $(<"$root/web/index.html") == b && $(<"$root/live.jar") == c ]]
mv "$root/web-error" "$root/web-fixed"
run
events maven,vite,database,restart
run --full
events maven,vite,database,restart
echo e > frontend/page
commit
touch "$root/web-error"
failure rolled-back
events vite
[[ $(<"$root/web/index.html") == d ]]
echo e > backend/app
commit
touch "$root/restart-error"
failure rollback-failed
[[ -f $root/state/pending ]]
failure failed
events ''
echo "Deployment tests passed."
