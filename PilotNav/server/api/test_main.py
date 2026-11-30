import tempfile
import unittest
from pathlib import Path

from fastapi import HTTPException

import main


class CommunityApiTests(unittest.TestCase):
    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.previous_database_path = main.DATABASE_PATH
        main.DATABASE_PATH = str(Path(self.temp_dir.name) / "pilotnav-test.sqlite3")
        main.init_db()

    def tearDown(self):
        main.DATABASE_PATH = self.previous_database_path
        self.temp_dir.cleanup()

    def test_report_is_returned_for_nearby_location(self):
        created = main.create_report(main.ReportCreate(
            kind="accident",
            lat=38.4123,
            lon=27.1234,
            client_id="device-reporter-0001",
        ))

        result = main.nearby_reports(lat=38.4123, lon=27.1234, radius_km=2)

        self.assertEqual(1, len(result["reports"]))
        self.assertEqual(created["id"], result["reports"][0]["id"])
        self.assertEqual("accident", result["reports"][0]["kind"])

    def test_report_cannot_receive_two_votes_from_same_device(self):
        created = main.create_report(main.ReportCreate(
            kind="roadwork",
            lat=38.4123,
            lon=27.1234,
            client_id="device-reporter-0002",
        ))
        vote = main.ReportVote(vote="confirm", client_id="device-voter-0001")

        result = main.vote_report(created["id"], vote)
        self.assertEqual(2, result["confirmations"])

        with self.assertRaises(HTTPException) as error:
            main.vote_report(created["id"], vote)
        self.assertEqual(409, error.exception.status_code)

    def test_traffic_is_hidden_until_three_distinct_devices_contribute(self):
        samples = [
            "traffic-device-0001",
            "traffic-device-0002",
            "traffic-device-0003",
        ]
        for client_id, speed in zip(samples[:2], (24, 27)):
            main.add_traffic_sample(main.TrafficSample(
                lat=38.4123,
                lon=27.1234,
                speed_kmh=speed,
                bearing=90,
                client_id=client_id,
            ))

        hidden = main.nearby_traffic(lat=38.4123, lon=27.1234, radius_km=2)
        self.assertEqual([], hidden["segments"])

        main.add_traffic_sample(main.TrafficSample(
            lat=38.4123,
            lon=27.1234,
            speed_kmh=33,
            bearing=90,
            client_id=samples[2],
        ))
        visible = main.nearby_traffic(lat=38.4123, lon=27.1234, radius_km=2)

        self.assertEqual(1, len(visible["segments"]))
        self.assertEqual(3, visible["segments"][0]["device_count"])
        self.assertEqual(27.0, visible["segments"][0]["median_speed_kmh"])

    def test_traffic_storage_uses_rounded_location_cells(self):
        main.add_traffic_sample(main.TrafficSample(
            lat=38.4123,
            lon=27.1234,
            speed_kmh=30,
            bearing=90,
            client_id="traffic-device-0004",
        ))

        with main.db() as connection:
            row = connection.execute(
                "SELECT cell_lat, cell_lon FROM traffic_samples LIMIT 1"
            ).fetchone()

        self.assertAlmostEqual(38.412, row["cell_lat"], places=3)
        self.assertAlmostEqual(27.123, row["cell_lon"], places=3)


if __name__ == "__main__":
    unittest.main()
