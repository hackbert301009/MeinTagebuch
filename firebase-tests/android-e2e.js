// Startet die Android-Tests, während der Firebase-Emulator läuft.
import { spawnSync } from 'node:child_process';

const windows = process.platform === 'win32';
const result = spawnSync(
  windows ? 'gradlew.bat' : './gradlew',
  ['testDebugUnitTest', '--tests', '*EmulatorScenarios', '--rerun', '--console=plain'],
  { cwd: '..', stdio: 'inherit', shell: windows, env: { ...process.env, FIREBASE_E2E: '1' } },
);
process.exit(result.status ?? 1);
