from pathlib import Path
import sys

root = Path(__file__).resolve().parent
sys.path.insert(0, str(root.parent / 'tools'))
from neo262 import build

observe = root / 'observe'
build(root, [root / 'core', observe / 'src'], observe / 'resources',
      [observe / 'addon', observe / 'test'], [
          'example.Example',
          'su.tactics.tsupollution.observe.VentCheck',
          'su.tactics.tsupollution.observe.GeneratorCheck',
          'su.tactics.tsupollution.observe.CombustionCheck',
          'su.tactics.tsupollution.observe.client.AirCheck',
          'su.tactics.tsupollution.observe.EcologyCheck',
          'su.tactics.tsupollution.observe.DemandCheck',
          'su.tactics.tsupollution.observe.client.DisplayCheck',
          'su.tactics.tsupollution.observe.client.LandCheck',
      ], nested=[
          ('xaeroworldmap-neoforge-1.21.1-1.47.0.jar', 'xaerolib-neoforge-1.21.1-1.7.3.jar'),
          ('sable-neoforge-1.21.1-2.0.6.jar', 'sable-companion-common-1.21.1-1.6.0.jar'),
      ])
