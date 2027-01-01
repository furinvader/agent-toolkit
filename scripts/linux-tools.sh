#!/usr/bin/env bash
# Pinned Linux x86_64 tools, local to this checkout. Supply a compatible JDK.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p .tools/{tmp,bin,clj/libexec}
cd .tools
curl -fsSL https://download.clojure.org/install/clojure-tools-1.12.8.1698.tar.gz | tar -xz
cp clojure-tools/*.edn clj/
cp clojure-tools/*.jar clj/libexec/
sed "s@PREFIX@$PWD/clj@g" clojure-tools/clojure >bin/clojure
curl -fsSL https://github.com/clj-kondo/clj-kondo/releases/download/v2026.12.07/clj-kondo-2026.12.07-linux-amd64.zip -o tmp/kondo.zip
python3 -m zipfile -e tmp/kondo.zip bin
curl -fsSL https://github.com/weavejester/cljfmt/releases/download/0.16.6/cljfmt-0.16.6-linux-amd64.tar.gz | tar -xz -C bin
sha256sum --check <<'DIGESTS'
6361a8bacdc690461cd4cdf986f8f42f717fd27c9aee1fab048eded452655181  bin/clj-kondo
8a06157cd01f34703fe3a4c7e028fe4e31a7faf5371ec6338a89bd367d117ed7  bin/cljfmt
6c84034e8a2ee06a5b7c8646a6c7663ecd7635c6add9011da0a15347c00b10d8  clj/libexec/clojure-tools-1.12.8.1698.jar
DIGESTS
chmod +x bin/{clojure,clj-kondo,cljfmt}
echo 'Use export PATH="$PWD/.tools/bin:$PATH" from the checkout root.'
