"""Small DEMO-only CI previews, retained when artifact storage is not readable by the workspace."""
from pathlib import Path
import base64
for name in ('charging-selection-equal-cards.png', 'charging-selection-accessibility.png', 'calendar-tariff.png', 'calendar-period.png', 'charging-phone-two-cars.png', 'charging-phone-detail.png', 'charging-one-car-light.png', 'charging-two-cars-light.png', 'charging-two-cars-dark.png', 'charging-selection.png', 'charging-stop-failure.png', 'map-markers-normal.png', 'map-markers-selected.png', 'map-marker-counts.png', 'map-native-snapshot.png'):
    candidates = [Path('app/build/reports/charging-preview') / name, Path('app/build/reports/partner-preview') / name]
    path = next((item for item in candidates if item.is_file()), candidates[0])
    if path.is_file() and path.stat().st_size < (1_500_000 if name.startswith('map-') else 512_000):
        data = base64.b64encode(path.read_bytes()).decode('ascii')
        print('QUBAT_PNG_BEGIN ' + name, flush=True)
        for offset in range(0, len(data), 4000):
            print(data[offset:offset+4000], flush=True)
        print('QUBAT_PNG_END', flush=True)
