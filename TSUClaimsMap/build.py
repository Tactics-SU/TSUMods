from pathlib import Path
import sys

root = Path(__file__).resolve().parent
sys.path.insert(0, str(root.parent / 'tools'))
from neo262 import build

build(root, [root / 'src/main/java'], root / 'src/main/resources',
      [root / 'src/test/java'], ['su.tactics.tsuclaimsmap.DeveloperCheck'])
