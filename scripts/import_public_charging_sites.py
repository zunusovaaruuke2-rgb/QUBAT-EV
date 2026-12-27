"""Build the offline directory from a public Bosh Charge map snapshot."""

import argparse
import hashlib
import json
import math
import re
from datetime import datetime
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[1] / 'app/src/main/assets'
SOURCE = 'https://tesla.bosh.kg/'
NETWORKS = {
    'SPARK KG': 'SPARK', 'WeWay': 'WEWAY', 'TazaTok': 'TAZATOK',
    'EVION': 'EVION', 'RedPay': 'REDPAY',
}
CONNECTOR_NAMES = {
    'GBT_DC': 'GB/T DC', 'GB/T': 'GB/T DC', 'GB/T (DC)': 'GB/T DC',
    'GBT_AC': 'GB/T AC', 'C_CCS1': 'CCS1', 'C_CCS2': 'CCS2',
    'Tesla NACS': 'NACS',
}


def distance_m(first, second):
    return 111_195 * math.hypot(
        first['lat'] - second['lat'],
        (first['lng'] - second['lng']) * math.cos(math.radians(first['lat'])),
    )


def legacy_point(row):
    return {'lat': row['lat'], 'lng': row['lon']}


def place_name(device):
    return re.split(r'\s+№\s*\d+', device['name'], maxsplit=1)[0].strip()


def address_key(row):
    address = re.sub(r'^(ош|бишкек)[,\s]+', '', row.get('address', '').lower())
    address = re.sub(r'^(?:ул(?:ица)?\.?|проспект|просп\.?)\s*', '', address)
    return re.sub(r'[^\w/]+', '', address)


def same_site(first, second):
    address = address_key(first)
    distance = distance_m(first, second)
    other_address = address_key(second)
    if distance <= 150 and any(ch.isdigit() for ch in address) and address == other_address:
        return True
    # Short/long spellings of one address can differ by a district and city suffix.
    if distance <= 45 and place_name(first).casefold() == place_name(second).casefold():
        house = re.compile(r'\d+(?:/\d+)*[а-яa-z]?(?=,|\s|$)')
        first_number = house.search(first.get('address', '').lower())
        second_number = house.search(second.get('address', '').lower())
        return bool(first_number and second_number and first_number[0] == second_number[0])
    return False


def public_device(device):
    return not device.get('restricted') and 'не для клиентов' not in device.get('address', '').lower()


def by_number(device):
    match = re.search(r'№\s*(\d+)', device['name'])
    return int(match[1]) if match else 0, device['id']


def build_site(network, title, address, point, devices):
    devices = sorted(devices, key=by_number)
    digest = hashlib.sha256(min(device['id'] for device in devices).encode()).hexdigest()[:16]
    connector_types = {
        CONNECTOR_NAMES.get(port.get('type'), port.get('type'))
        for device in devices for port in device.get('connectors', [])
        if port.get('type') and port.get('type') not in {'UNKNOWN', 'C_G105'}
    }
    equipment = []
    for index, device in enumerate(devices, start=1):
        number = re.search(r'№\s*(\d+)', device['name'])
        power = re.search(r'\bDC\s*(\d+)', device['name'], re.I)
        equipment.append({
            'number': number[1] if number else str(index),
            'powerKw': device.get('powerKw') or (int(power[1]) if power else None),
            'connectorCount': device.get('totalConnectors'),
            'liveId': device['id'],
        })
    return {
        'id': f'{network.lower()}-bosh-{digest}', 'network': network, 'title': title,
        'address': address, 'lat': round(point['lat'], 7), 'lon': round(point['lng'], 7),
        'source': SOURCE, 'connectors': sorted(connector_types), 'equipment': equipment,
    }


def import_snapshot(snapshot):
    rows = []
    grouped_sites = []
    for site in snapshot['sites']:
        network = NETWORKS.get(site['operator'])
        devices = [device for device in site['devices'] if public_device(device)]
        if network and devices and public_device(site):
            for existing_network, previous, combined in grouped_sites:
                if existing_network == network and same_site(previous, site):
                    combined.extend(device for device in devices if device['id'] not in {item['id'] for item in combined})
                    break
            else:
                grouped_sites.append((network, site, devices))
    for network, site, devices in grouped_sites:
        rows.append(build_site(network, site['name'], site['address'], site, devices))

    groups = []
    for device in sorted(snapshot['stations'], key=lambda item: item['id']):
        network = NETWORKS.get(device['operator'])
        if not network or not public_device(device):
            continue
        for group_network, devices in groups:
            if group_network == network and any(same_site(previous, device) for previous in devices):
                devices.append(device)
                break
        else:
            groups.append((network, [device]))

    for network, devices in groups:
        primary = min(devices, key=lambda candidate: sum(distance_m(candidate, other) for other in devices))
        title = place_name(primary) if len(devices) > 1 else primary['name']
        rows.append(build_site(network, title, primary['address'], primary, devices))

    # Preserve existing catalog IDs and search names where the source confirms the same location.
    for row in json.loads((ASSETS / 'charging-sites-operators.json').read_text()):
        candidates = [site for site in rows if site['network'] == row['network']]
        if not candidates:
            continue
        nearest = min(candidates, key=lambda site: distance_m(legacy_point(site), legacy_point(row)))
        if distance_m(legacy_point(nearest), legacy_point(row)) <= 45:
            nearest.update(id=row['id'], title=row['title'], address=row['address'])

    return sorted(rows, key=lambda site: (site['network'], site['title'].casefold(), site['id']))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('snapshot', type=Path)
    args = parser.parse_args()
    payload = json.loads(args.snapshot.read_text())
    for name in NETWORKS.values():
        metadata = payload['meta'].get(name.lower(), {})
        if metadata.get('source') != 'live' or not metadata.get('updatedAt'):
            parser.error(f'{name} snapshot is unavailable')
        datetime.fromisoformat(metadata['updatedAt'])
    rows = import_snapshot(payload)
    target = ASSETS / 'charging-sites-bosh.json'
    target.write_text('[\n' + ',\n'.join(json.dumps(row, ensure_ascii=False, separators=(',', ':')) for row in rows) + '\n]\n')


if __name__ == '__main__':
    main()
