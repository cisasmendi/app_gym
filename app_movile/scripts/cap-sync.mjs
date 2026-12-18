import { spawnSync } from 'node:child_process'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = join(dirname(fileURLToPath(import.meta.url)), '..')
const capBin = join(root, 'node_modules', '@capacitor', 'cli', 'bin', 'capacitor')
const isWindows = process.platform === 'win32'
const platforms = isWindows ? ['android'] : ['android', 'ios']

for (const platform of platforms) {
  const result = spawnSync(process.execPath, [capBin, 'sync', platform], {
    cwd: root,
    stdio: 'inherit',
  })
  if (result.status !== 0) {
    process.exit(result.status ?? 1)
  }
}

if (isWindows) {
  console.warn('[cap-sync] iOS omitido en Windows: sincronizalo desde macOS con `npm run ios`.')
}
