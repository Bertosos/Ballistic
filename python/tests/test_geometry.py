import numpy as np

from ballistic.camera import Camera, ground_error_jacobian
from ballistic.court import (
    BALL_RADIUS,
    COURT_KEYPOINTS,
    CourtCalibration,
    CourtHalf,
    Side,
    call_ball,
    half_court,
    serve_zone,
    service_box,
    ServeZone,
)

CAM = Camera.look_at([0.5, -19.0, 3.5], [0, 2.0, 0], hfov_deg=70)


def test_service_boxes_are_diagonal():
    # Aufschläger nah rechts (Deuce, x>0) -> Ziel fern links aus Kamerasicht (x<0)
    far_deuce = service_box(Side.FAR, CourtHalf.DEUCE)
    assert far_deuce.x_max == 0 and far_deuce.y_min == 0
    near_deuce = service_box(Side.NEAR, CourtHalf.DEUCE)
    assert near_deuce.x_min == 0 and near_deuce.y_max == 0


def test_line_is_in():
    box = service_box(Side.FAR, CourtHalf.DEUCE)
    assert call_ball(-1.0, 6.40, box).is_in  # genau auf der Linie
    c = call_ball(-1.0, 6.45, box)
    assert not c.is_in and abs(c.distance_m + 0.05) < 1e-9
    assert call_ball(0.0, -11.885, half_court(Side.NEAR)).is_in


def test_serve_zone():
    assert serve_zone(0.3) is ServeZone.T
    assert serve_zone(-2.0) is ServeZone.BODY
    assert serve_zone(4.0) is ServeZone.WIDE


def test_homography_roundtrip():
    pts = {n: tuple(CAM.project([xy])[0]) for n, xy in COURT_KEYPOINTS.items()}
    cal = CourtCalibration.from_keypoints(pts)
    assert cal.reprojection_error_px(pts) < 1e-6
    xy = cal.to_court(CAM.project([[1.0, 5.0]]))[0]
    assert np.allclose(xy, [1.0, 5.0], atol=1e-6)


def test_camera_from_homography_recovers_focal_and_pose():
    cal = CourtCalibration.from_keypoints(
        {n: tuple(CAM.project([xy])[0]) for n, xy in COURT_KEYPOINTS.items()}
    )
    rec = Camera.from_ground_homography(cal.H_court_to_img, CAM.width, CAM.height)
    assert abs(rec.focal_px - CAM.focal_px) / CAM.focal_px < 1e-3
    assert np.allclose(rec.center, CAM.center, atol=1e-2)
    X = np.array([[1.0, 10.0, 1.5], [-3.0, -5.0, 0.8]])
    assert np.allclose(rec.project(X), CAM.project(X), atol=0.05)


def test_ball_center_projection_bias():
    """Ballmitte (3,3 cm hoch) mit Boden-Homographie -> systematisch zu weit."""
    p = np.array([[0.0, 11.0, BALL_RADIUS]])
    uv = CAM.project(p)
    naive = CAM.backproject_to_height(uv, 0.0)[0]
    correct = CAM.backproject_to_height(uv, BALL_RADIUS)[0]
    assert np.allclose(correct, [0.0, 11.0], atol=1e-6)
    assert naive[1] - 11.0 > 0.2  # > 20 cm Fehler an der fernen Grundlinie


def test_far_baseline_resolution_worse_than_near():
    J_far = ground_error_jacobian(CAM, (0, 11.885))
    J_near = ground_error_jacobian(CAM, (0, -11.885))
    assert abs(J_far[1, 1]) > 10 * abs(J_near[1, 1])
