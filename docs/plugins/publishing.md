# Publishing to the community list

Every headset's plugin browser reads
[`community/index.json`](../../community/index.json) from this repository. To be listed, add an
entry with a pull request.

## Steps

1. Put your plugin's source in a public repository (so people can read what they install).
2. Raise `version` in `manifest.json`, then pack:

   ```sh
   node plugins/tools/spk.mjs pack my-plugin --download https://github.com/you/repo/releases/download/v1.0.0/io.github.you.myplugin-1.0.0.zip
   ```

3. Create a GitHub release in your repository and attach the `.zip` from `my-plugin/dist/`.
   Do not change the file after that: its SHA-256 is checked on every install.
4. Fork this repository, add the entry `spk pack` printed to the `plugins` list in
   `community/index.json` (keep the list sorted by `id`), fill in `download` and `source`,
   and run:

   ```sh
   node plugins/tools/spk.mjs check-index
   ```

5. Open a pull request. CI checks the list; a maintainer reads your code and tries it.

## Entry fields

| Field | Required | Notes |
| --- | --- | --- |
| `id`, `name`, `version`, `description`, `author` | yes | Same as the manifest. The installer refuses packages whose id or version differ. |
| `download` | yes | https link to the `.zip`. |
| `sha256` | yes | From `spk pack`. |
| `size` | yes | Zip size in bytes, from `spk pack`. |
| `permissions` | yes | Same as the manifest. The installer refuses packages that ask for more. |
| `kinds` | yes | Which of `widgets`, `panels`, `themes`, `environments`, `palmActions` it adds. |
| `source` | yes | https link to the source code. |
| `icon` | no | https link to a square icon, at most 64 KB. |
| `homepage`, `license`, `minHostVersion` | no | |
| `tags` | no | Up to 5 lowercase words, like `productivity`, `game`. |
| `screenshots` | no | Up to 4 https image links. |

## Updates

Release a new zip with a higher version, then change `version`, `download`, `sha256`, `size`
(and `permissions` if they changed) in your entry with a new pull request. Headsets offer the
update; new permissions need the user's yes.

## Review checklist (for maintainers)

- The source link matches the zip (`spk pack` on the tagged source gives the same sha256).
- Permissions are the minimum the plugin needs, and the description says why.
- No obfuscated code, no attempts to get around the sandbox (WebRTC, odd iframes).
- It works in the dev harness and, ideally, in a headset.
- The license allows people to use and share it.
