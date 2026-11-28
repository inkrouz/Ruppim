package cn.nukkit.level.structure;

import java.util.*;

import static cn.nukkit.level.structure.VanillaStructureData.num;

/**
 * Builds the piece layout of a structure. The result depends only on the random seed.
 * Heights are relative to an "anchor" column which is resolved when the world is available.
 */
final class StructureAssembler {

    private static final String[] DIRS = {"north", "east", "south", "west"};

    /** Height column: the surface at (x, z) is measured lazily. */
    static final class Anchor {
        final int x, z;

        Anchor(int x, int z) {
            this.x = x;
            this.z = z;
        }
    }

    static final class Piece {
        VanillaStructureData.Template template;
        int rotation;
        int x, z;
        /** y relative to the anchor surface, or absolute if anchor is null */
        int y;
        /** y used only for the overlap check, as if the ground was flat */
        int flatY;
        Anchor anchor;
        /** every column follows the terrain */
        boolean terrain;
        boolean keepTerrainAir;
        int depth;

        int sizeX() {
            return (rotation & 1) == 0 ? template.s[0] : template.s[2];
        }

        int sizeZ() {
            return (rotation & 1) == 0 ? template.s[2] : template.s[0];
        }

        Box box() {
            return new Box(x, flatY, z, x + sizeX() - 1, flatY + template.s[1] - 1, z + sizeZ() - 1);
        }
    }

    record Box(int x1, int y1, int z1, int x2, int y2, int z2) {
        boolean intersects(Box o) {
            return x1 <= o.x2 && x2 >= o.x1 && y1 <= o.y2 && y2 >= o.y1 && z1 <= o.z2 && z2 >= o.z1;
        }

        boolean contains(int x, int y, int z) {
            return x >= x1 && x <= x2 && y >= y1 && y <= y2 && z >= z1 && z <= z2;
        }

        boolean containsHorizontally(Box o) {
            return o.x1 >= x1 && o.x2 <= x2 && o.z1 >= z1 && o.z2 <= z2;
        }

        boolean contains(Box o) {
            return contains(o.x1, o.y1, o.z1) && contains(o.x2, o.y2, o.z2);
        }
    }

    private record Jigsaw(int x, int y, int z, String front, String top, String name, String target, String pool, String joint) {
    }

    /** local position -> rotated local position (clockwise, 90 degrees per step) */
    static int[] rotatePos(int x, int z, int rotation, int sizeX, int sizeZ) {
        return switch (rotation) {
            case 1 -> new int[]{sizeZ - 1 - z, x};
            case 2 -> new int[]{sizeX - 1 - x, sizeZ - 1 - z};
            case 3 -> new int[]{z, sizeX - 1 - x};
            default -> new int[]{x, z};
        };
    }

    private static String rotateDir(String dir, int rotation) {
        for (int i = 0; i < 4; i++) {
            if (DIRS[i].equals(dir)) {
                return DIRS[(i + rotation) % 4];
            }
        }
        return dir;
    }

    private static int[] offset(String dir) {
        return switch (dir) {
            case "north" -> new int[]{0, 0, -1};
            case "south" -> new int[]{0, 0, 1};
            case "east" -> new int[]{1, 0, 0};
            case "west" -> new int[]{-1, 0, 0};
            case "up" -> new int[]{0, 1, 0};
            default -> new int[]{0, -1, 0};
        };
    }

    private static String opposite(String dir) {
        return switch (dir) {
            case "north" -> "south";
            case "south" -> "north";
            case "east" -> "west";
            case "west" -> "east";
            case "up" -> "down";
            default -> "up";
        };
    }

    private static List<Jigsaw> jigsaws(VanillaStructureData.Template t, int rotation) {
        List<Jigsaw> result = new ArrayList<>(t.j.size());
        for (Object[] j : t.j) {
            int[] pos = rotatePos(num(j[0]), num(j[2]), rotation, t.s[0], t.s[2]);
            String[] orientation = ((String) j[3]).split("_");
            result.add(new Jigsaw(pos[0], num(j[1]), pos[1],
                    rotateDir(orientation[0], rotation), rotateDir(orientation[1], rotation),
                    (String) j[4], (String) j[5], (String) j[6], (String) j[7]));
        }
        return result;
    }

    private static List<Object[]> shuffledElements(VanillaStructureData.Pool pool, Random random) {
        // weighted random order
        List<Object[]> remaining = new ArrayList<>(pool.e);
        List<Object[]> result = new ArrayList<>();
        int total = remaining.stream().mapToInt(e -> num(e[1])).sum();
        while (!remaining.isEmpty() && total > 0) {
            int pick = random.nextInt(total);
            for (Iterator<Object[]> it = remaining.iterator(); it.hasNext(); ) {
                Object[] element = it.next();
                pick -= num(element[1]);
                if (pick < 0) {
                    total -= num(element[1]);
                    it.remove();
                    if (!result.contains(element)) {
                        result.add(element);
                    }
                    break;
                }
            }
        }
        return result;
    }

    static List<Piece> jigsaw(VanillaStructureData data, VanillaStructureData.Structure structure,
                              int startX, int startZ, int startY, boolean surface, Random random) {
        List<Piece> pieces = new ArrayList<>();
        VanillaStructureData.Pool startPool = data.pools.get(structure.pool);
        if (startPool == null) {
            return pieces;
        }
        Object[] element = shuffledElements(startPool, random).stream()
                .filter(e -> !((String) e[0]).isEmpty()).findFirst().orElse(null);
        if (element == null) {
            return pieces;
        }
        Piece start = new Piece();
        start.template = data.templates.get((String) element[0]);
        start.rotation = random.nextInt(4);
        start.x = startX - start.sizeX() / 2;
        start.z = startZ - start.sizeZ() / 2;
        start.y = startY;
        if (!structure.anchor.isEmpty()) {
            for (Jigsaw j : jigsaws(start.template, start.rotation)) {
                if (j.name.equals(structure.anchor)) {
                    start.x = startX - j.x;
                    start.z = startZ - j.z;
                    start.y = startY - j.y;
                    break;
                }
            }
        }
        start.flatY = start.y;
        start.anchor = surface ? new Anchor(startX, startZ) : null;
        start.keepTerrainAir = num(element[3]) == 1;
        pieces.add(start);

        // pieces placed inside another piece (parent -> its inner children)
        Map<Piece, List<Box>> inner = new IdentityHashMap<>();
        Deque<Piece> queue = new ArrayDeque<>();
        queue.add(start);
        int maxDistance = Math.min(structure.max, 116);

        while (!queue.isEmpty() && pieces.size() < 400) {
            Piece parent = queue.poll();
            List<Jigsaw> parentJigsaws = jigsaws(parent.template, parent.rotation);
            Collections.shuffle(parentJigsaws, random);
            Box parentBox = parent.box();

            for (Jigsaw jigsaw : parentJigsaws) {
                VanillaStructureData.Pool pool = data.pools.get(jigsaw.pool);
                if (pool == null) {
                    continue;
                }
                List<Object[]> candidates = new ArrayList<>();
                if (parent.depth < structure.size) {
                    candidates.addAll(shuffledElements(pool, random));
                }
                VanillaStructureData.Pool fallback = data.pools.get(pool.f);
                if (fallback != null) {
                    candidates.addAll(shuffledElements(fallback, random));
                }

                int[] front = offset(jigsaw.front);
                int tx = parent.x + jigsaw.x + front[0];
                int ty = parent.flatY + jigsaw.y + front[1];
                int tz = parent.z + jigsaw.z + front[2];
                boolean inside = parentBox.contains(tx, ty, tz);

                search:
                for (Object[] candidate : candidates) {
                    if (((String) candidate[0]).isEmpty()) {
                        break;
                    }
                    VanillaStructureData.Template template = data.templates.get((String) candidate[0]);
                    boolean childTerrain = "terrain_matching".equals(candidate[2]);
                    List<Integer> rotations = new ArrayList<>(List.of(0, 1, 2, 3));
                    Collections.shuffle(rotations, random);
                    for (int rotation : rotations) {
                        for (Jigsaw other : jigsaws(template, rotation)) {
                            if (!other.name.equals(jigsaw.target) || !other.front.equals(opposite(jigsaw.front))) {
                                continue;
                            }
                            boolean vertical = jigsaw.front.equals("up") || jigsaw.front.equals("down");
                            if (vertical && "aligned".equals(jigsaw.joint) && !jigsaw.top.equals(other.top)) {
                                continue;
                            }
                            Piece child = new Piece();
                            child.template = template;
                            child.rotation = rotation;
                            child.x = tx - other.x;
                            child.z = tz - other.z;
                            child.flatY = ty - other.y;
                            child.depth = parent.depth + 1;
                            child.terrain = childTerrain;
                            child.keepTerrainAir = num(candidate[3]) == 1;

                            Box box = child.box();
                            if (Math.max(Math.abs(box.x1 - startX), Math.abs(box.x2 - startX)) > maxDistance
                                    || Math.max(Math.abs(box.z1 - startZ), Math.abs(box.z2 - startZ)) > maxDistance) {
                                continue;
                            }
                            // villages and outposts: houses inside a square may be taller than the square piece
                            if (inside && !(structure.surface ? parentBox.containsHorizontally(box) : parentBox.contains(box))) {
                                continue;
                            }
                            boolean collides = false;
                            if (inside) {
                                for (Box sibling : inner.getOrDefault(parent, List.of())) {
                                    if (sibling.intersects(box)) {
                                        collides = true;
                                        break;
                                    }
                                }
                            } else {
                                for (Piece existing : pieces) {
                                    if (existing.box().intersects(box)) {
                                        collides = true;
                                        break;
                                    }
                                }
                            }
                            if (collides) {
                                continue;
                            }

                            if (childTerrain) {
                                child.y = 0;
                            } else if (parent.terrain) {
                                child.anchor = new Anchor(parent.x + jigsaw.x, parent.z + jigsaw.z);
                                child.y = 1 - other.y;
                            } else {
                                child.anchor = parent.anchor;
                                child.y = parent.y + jigsaw.y + front[1] - other.y;
                            }
                            if (inside) {
                                inner.computeIfAbsent(parent, k -> new ArrayList<>()).add(box);
                            }
                            pieces.add(child);
                            queue.add(child);
                            break search;
                        }
                    }
                }
            }
        }
        return pieces;
    }

    /** Structure made of a single template. */
    static Piece single(VanillaStructureData data, String name, int x, int z, int y, boolean surface, Random random) {
        Piece piece = new Piece();
        piece.template = data.templates.get(name);
        piece.rotation = random.nextInt(4);
        piece.x = x - piece.sizeX() / 2;
        piece.z = z - piece.sizeZ() / 2;
        piece.y = y;
        piece.flatY = y;
        piece.anchor = surface ? new Anchor(x, z) : null;
        return piece;
    }
}
