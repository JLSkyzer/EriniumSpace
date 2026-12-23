"""Writes the model of the example skiff: space-example/src/main/resources/axion/models/skiff.glb.

The example is the documentation of the engine, so its model is made here, from a few boxes, and nothing is copied from
AxionEngine. A glTF binary needs a mesh per visible part and an empty node (an "empty" in Blender) for every point the
definition talks about. AxionEngine reads what a node is from its `extras.axion.role`:

    chassis            the root; its front is -Z, +X is its right, +Y its top (AxionEngine, section 6.5 of its assets guide)
      hull, wing, ...  meshes, drawn as they are
      collider         one box, role "collider": what the physics engine bumps into; never drawn
      siege_pilote     where the pilot sits (the definition's seat names this node)
      siege_passager   where the passenger sits
      tuyere           where the thruster is; it pushes along its own -Z
      ancre            role "socket": the point a rope is tied to

Standard library only, and the same bytes every time. From the root of the repository:

    python tools/skiff-model.py
"""

import json
import struct
from pathlib import Path

OUT = Path(__file__).resolve().parents[1] / "space-example/src/main/resources/axion/models/skiff.glb"

# name, base colour, metallic, roughness
MATERIALS = [
    ("hull", [0.62, 0.66, 0.72, 1.0], 0.6, 0.45),
    ("accent", [0.9, 0.38, 0.1, 1.0], 0.2, 0.5),
    ("dark", [0.1, 0.1, 0.12, 1.0], 0.7, 0.6),
    ("glass", [0.25, 0.55, 0.8, 1.0], 0.0, 0.1),
]
HULL, ACCENT, DARK, GLASS = range(4)

# Where things are, in blocks from the origin of the chassis: the tail is at +Z.
PILOT = (0.0, 0.55, -0.35)
PASSENGER = (0.0, 0.55, 0.6)
NOZZLE = (0.0, 0.35, 1.55)
ANCHOR = (0.0, 0.3, 1.7)


def box(cx, cy, cz, hx, hy, hz):
    """The 12 triangles of a box of centre (cx, cy, cz) and half sides (hx, hy, hz): (a, b, c, normal)."""
    faces = []
    for axis in range(3):
        for sign in (-1, 1):
            n = [0, 0, 0]
            n[axis] = sign
            u, v = [(1, 2), (2, 0), (0, 1)][axis]
            corners = []
            for du, dv in ((-1, -1), (1, -1), (1, 1), (-1, 1)):
                p = [0.0, 0.0, 0.0]
                p[axis] = (cx, cy, cz)[axis] + sign * (hx, hy, hz)[axis]
                p[u] = (cx, cy, cz)[u] + du * (hx, hy, hz)[u]
                p[v] = (cx, cy, cz)[v] + dv * (hx, hy, hz)[v]
                corners.append(tuple(p))
            a, b, c, d = corners
            # Counter-clockwise seen from outside: the cross product of the first edges points along the normal.
            ab = [b[i] - a[i] for i in range(3)]
            ac = [c[i] - a[i] for i in range(3)]
            cross = [ab[1] * ac[2] - ab[2] * ac[1], ab[2] * ac[0] - ab[0] * ac[2], ab[0] * ac[1] - ab[1] * ac[0]]
            if sum(cross[i] * n[i] for i in range(3)) < 0:
                b, d = d, b
            faces.append((a, b, c, tuple(n)))
            faces.append((a, c, d, tuple(n)))
    return faces


class Glb:
    def __init__(self):
        self.data = bytearray()
        self.views = []
        self.accessors = []
        self.meshes = []
        self.nodes = []

    def mesh(self, name, triangles, material):
        positions, normals = [], []
        for a, b, c, n in triangles:
            for corner in (a, b, c):
                positions.append(tuple(float(x) for x in corner))
                normals.append(tuple(float(x) for x in n))
        first = len(self.accessors)
        for values, bounds in ((positions, True), (normals, False)):
            start = len(self.data)
            for value in values:
                self.data += struct.pack("<3f", *value)
            self.views.append({"buffer": 0, "byteOffset": start, "byteLength": len(self.data) - start,
                               "target": 34962})
            accessor = {"bufferView": len(self.views) - 1, "componentType": 5126, "count": len(values),
                        "type": "VEC3"}
            if bounds:
                accessor["min"] = [min(v[i] for v in values) for i in range(3)]
                accessor["max"] = [max(v[i] for v in values) for i in range(3)]
            self.accessors.append(accessor)
        self.meshes.append({"name": name, "primitives": [
            {"attributes": {"POSITION": first, "NORMAL": first + 1}, "material": material}]})
        return len(self.meshes) - 1

    def node(self, name, translation=None, mesh=None, role=None, children=None):
        node = {"name": name}
        if translation:
            node["translation"] = list(translation)
        if mesh is not None:
            node["mesh"] = mesh
        if role:
            node["extras"] = {"axion": role}
        if children:
            node["children"] = children
        self.nodes.append(node)
        return len(self.nodes) - 1

    def bytes(self):
        # A parent comes before its children: the order AxionEngine compiles them in.
        root = len(self.nodes) - 1
        order = [root]
        for index in order:
            order.extend(self.nodes[index].get("children", []))
        renumber = {old: new for new, old in enumerate(order)}
        nodes = []
        for old in order:
            node = dict(self.nodes[old])
            if "children" in node:
                node["children"] = [renumber[child] for child in node["children"]]
            nodes.append(node)
        document = {
            "asset": {"version": "2.0", "generator": "Erinium Space example, tools/skiff-model.py"},
            "scene": 0, "scenes": [{"nodes": [0]}], "nodes": nodes, "meshes": self.meshes,
            "materials": [{"name": n, "pbrMetallicRoughness": {"baseColorFactor": c, "metallicFactor": m,
                                                              "roughnessFactor": r}} for n, c, m, r in MATERIALS],
            "accessors": self.accessors, "bufferViews": self.views,
            "buffers": [{"byteLength": len(self.data)}],
        }
        text = json.dumps(document, separators=(",", ":")).encode("utf-8")
        text += b" " * (-len(text) % 4)
        binary = bytes(self.data) + b"\0" * (-len(self.data) % 4)
        total = 12 + 8 + len(text) + 8 + len(binary)
        return (struct.pack("<4sII", b"glTF", 2, total) + struct.pack("<I4s", len(text), b"JSON") + text
                + struct.pack("<I4s", len(binary), b"BIN\0") + binary)


def model():
    glb = Glb()
    hull = box(0, 0.3, 0.1, 0.45, 0.2, 1.5) + box(0, 0.35, -1.6, 0.3, 0.14, 0.2)
    wings = box(-0.75, 0.25, 0.9, 0.3, 0.04, 0.5) + box(0.75, 0.25, 0.9, 0.3, 0.04, 0.5)
    canopy = box(0, 0.62, 0.12, 0.34, 0.12, 0.95)
    seats = box(*PILOT, 0.18, 0.05, 0.18) + box(*PASSENGER, 0.18, 0.05, 0.18)
    nozzle = box(0, 0, 0, 0.16, 0.16, 0.14)
    collider = box(0, 0.35, 0.1, 0.5, 0.3, 1.7)
    children = [
        glb.node("hull", mesh=glb.mesh("hull", hull, HULL)),
        glb.node("wings", mesh=glb.mesh("wings", wings, ACCENT)),
        glb.node("canopy", mesh=glb.mesh("canopy", canopy, GLASS)),
        glb.node("seats", mesh=glb.mesh("seats", seats, DARK)),
        glb.node("collider", mesh=glb.mesh("collider", collider, HULL),
                 role={"role": "collider", "shape": "auto_box"}),
        glb.node("siege_pilote", PILOT),
        glb.node("siege_passager", PASSENGER),
        glb.node("tuyere", NOZZLE, children=[glb.node("nozzle_view", mesh=glb.mesh("nozzle", nozzle, DARK))]),
        glb.node("ancre", ANCHOR, role={"role": "socket"}),
    ]
    glb.node("chassis", children=children)
    return glb.bytes()


if __name__ == "__main__":
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_bytes(model())
    print(f"{OUT} ({OUT.stat().st_size} bytes)")
