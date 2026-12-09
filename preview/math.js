// Geometry for the Roomtop preview: camera, rays, window placement and snapping.
// Units are meters. +x right, +y up, +z toward where you first stand (so -z is forward).
// Works in the browser (window.RoomMath) and in Node (module.exports) for tests.
// SPDX-License-Identifier: GPL-3.0-or-later
(function (root) {
  'use strict';
  var PX_PER_METER = 1000; // same scale as the plugin dev harness and the headset panels

  function v(x, y, z) { return { x: x, y: y, z: z }; }
  function add(a, b) { return v(a.x + b.x, a.y + b.y, a.z + b.z); }
  function sub(a, b) { return v(a.x - b.x, a.y - b.y, a.z - b.z); }
  function scale(a, s) { return v(a.x * s, a.y * s, a.z * s); }
  function dot(a, b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
  function cross(a, b) { return v(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x); }
  function len(a) { return Math.sqrt(dot(a, a)); }
  function norm(a) { var l = len(a) || 1; return scale(a, 1 / l); }
  function clamp(x, lo, hi) { return Math.max(lo, Math.min(hi, x)); }

  /** Camera basis. yaw > 0 turns left, pitch > 0 looks up. */
  function basis(yaw, pitch) {
    var f = v(-Math.sin(yaw) * Math.cos(pitch), Math.sin(pitch), -Math.cos(yaw) * Math.cos(pitch));
    var r = v(Math.cos(yaw), 0, -Math.sin(yaw));
    var u = cross(r, f);
    return { f: f, r: r, u: u, b: scale(f, -1) };
  }

  /**
   * CSS matrix3d for the world container: maps world CSS pixels (x right, y down, z toward you)
   * to camera space. The container also gets translateZ(perspective) in front of it.
   */
  function viewMatrix(cam) {
    var S = PX_PER_METER, B = basis(cam.yaw, cam.pitch), c = cam.pos;
    var r = B.r, u = B.u, b = B.b;
    return [
      r.x, -u.x, b.x, 0,
      -r.y, u.y, -b.y, 0,
      r.z, -u.z, b.z, 0,
      -S * dot(c, r), S * dot(c, u), -S * dot(c, b), 1
    ];
  }

  /** Axes of a flat object: R right, U up (in its own plane), N the way its front faces. */
  function axes(ry, tilt) {
    tilt = tilt || 0; // radians; positive leans the top away from the front
    var R = v(Math.cos(ry), 0, -Math.sin(ry));
    var N0 = v(Math.sin(ry), 0, Math.cos(ry));
    var U = add(scale(v(0, 1, 0), Math.cos(tilt)), scale(N0, -Math.sin(tilt)));
    var N = cross(R, U);
    return { R: R, U: U, N: N };
  }

  /** CSS matrix3d that puts an element of w×h meters (drawn at PX_PER_METER) centered at q. */
  function placeMatrix(q, w, h, ry, tilt) {
    var S = PX_PER_METER, A = axes(ry, tilt), R = A.R, U = A.U, N = A.N;
    var o = add(add(scale(q, S), scale(R, -S * w / 2)), scale(U, S * h / 2));
    return [
      R.x, -R.y, R.z, 0,
      -U.x, U.y, -U.z, 0,
      N.x, -N.y, N.z, 0,
      o.x, -o.y, o.z, 1
    ];
  }

  /** Same as placeMatrix but with explicit axes, for floors and box faces. */
  function placeMatrixAxes(q, w, h, R, U) {
    var S = PX_PER_METER, N = cross(R, U);
    var o = add(add(scale(q, S), scale(R, -S * w / 2)), scale(U, S * h / 2));
    return [R.x, -R.y, R.z, 0, -U.x, U.y, -U.z, 0, N.x, -N.y, N.z, 0, o.x, -o.y, o.z, 1];
  }

  /** Direction of the ray through a screen point (px from the viewport center, y down). */
  function rayDir(cam, sx, sy, perspective) {
    var B = basis(cam.yaw, cam.pitch);
    return norm(add(add(scale(B.r, sx), scale(B.u, -sy)), scale(B.f, perspective)));
  }

  /** Where a ray hits the plane through p with normal n, or null. */
  function hitPlane(origin, dir, p, n) {
    var d = dot(dir, n);
    if (Math.abs(d) < 1e-6) return null;
    var t = dot(sub(p, origin), n) / d;
    return t > 0 ? add(origin, scale(dir, t)) : null;
  }

  /** Yaw that turns a window at q to face the point `to`. */
  function faceYaw(q, to) {
    var d = sub(to, q);
    return Math.atan2(d.x, d.z);
  }

  /** The perspective (px) that gives a horizontal field of view of fovDeg on a viewport this wide. */
  function perspectiveFor(width, fovDeg) {
    return (width / 2) / Math.tan((fovDeg * Math.PI / 180) / 2);
  }

  /** Keeps a point inside the room box with a margin. */
  function clampToRoom(q, room, margin) {
    margin = margin || 0.05;
    return v(
      clamp(q.x, room.minX + margin, room.maxX - margin),
      clamp(q.y, 0.05, room.height - 0.05),
      clamp(q.z, room.minZ + margin, room.maxZ - margin)
    );
  }

  /** The four walls of a room: a point on each, its normal (pointing into the room) and its yaw. */
  function walls(room) {
    return [
      { name: 'back', p: v(0, 0, room.minZ), n: v(0, 0, 1), ry: 0 },
      { name: 'front', p: v(0, 0, room.maxZ), n: v(0, 0, -1), ry: Math.PI },
      { name: 'left', p: v(room.minX, 0, 0), n: v(1, 0, 0), ry: Math.PI / 2 },
      { name: 'right', p: v(room.maxX, 0, 0), n: v(-1, 0, 0), ry: -Math.PI / 2 }
    ];
  }

  var SNAP_DISTANCE = 0.3; // meters
  var WALL_GAP = 0.01;

  /**
   * Snap a released window to a nearby wall (flat on it) or desk (standing on it).
   * Returns { q, ry, snapped: 'wall:back' | 'desk' | null }.
   */
  function snap(win, room) {
    var best = null;
    walls(room).forEach(function (wall) {
      var dist = dot(sub(win.q, wall.p), wall.n);
      if (dist > -0.05 && dist < SNAP_DISTANCE && (!best || dist < best.dist)) best = { wall: wall, dist: dist };
    });
    if (best) {
      var w = best.wall;
      var q = add(win.q, scale(w.n, WALL_GAP - best.dist));
      // Keep the whole window on the wall, between floor and ceiling.
      var half = win.w / 2, hh = win.h / 2;
      if (w.name === 'back' || w.name === 'front') q.x = clamp(q.x, room.minX + half, room.maxX - half);
      else q.z = clamp(q.z, room.minZ + half, room.maxZ - half);
      q.y = clamp(q.y, hh + 0.02, room.height - hh - 0.02);
      return { q: q, ry: w.ry, snapped: 'wall:' + w.name };
    }
    var desks = room.desks || [];
    for (var i = 0; i < desks.length; i++) {
      var d = desks[i];
      var bottom = win.q.y - win.h / 2;
      if (Math.abs(bottom - d.top) < 0.2 && win.q.x > d.minX && win.q.x < d.maxX && win.q.z > d.minZ && win.q.z < d.maxZ) {
        return { q: v(win.q.x, d.top + win.h / 2 + 0.005, win.q.z), ry: win.ry, snapped: 'desk' };
      }
    }
    return { q: win.q, ry: win.ry, snapped: null };
  }

  /** Angle in degrees between where the camera looks and the direction to q. */
  function angleFromView(cam, q) {
    var B = basis(cam.yaw, cam.pitch);
    var d = norm(sub(q, cam.pos));
    return Math.acos(clamp(dot(B.f, d), -1, 1)) * 180 / Math.PI;
  }

  var api = {
    PX_PER_METER: PX_PER_METER, SNAP_DISTANCE: SNAP_DISTANCE,
    v: v, add: add, sub: sub, scale: scale, dot: dot, cross: cross, len: len, norm: norm, clamp: clamp,
    basis: basis, viewMatrix: viewMatrix, axes: axes, placeMatrix: placeMatrix, placeMatrixAxes: placeMatrixAxes,
    rayDir: rayDir, hitPlane: hitPlane, faceYaw: faceYaw, perspectiveFor: perspectiveFor,
    clampToRoom: clampToRoom, walls: walls, snap: snap, angleFromView: angleFromView
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else root.RoomMath = api;
})(this);
