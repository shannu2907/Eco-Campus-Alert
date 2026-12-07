package com.campus;

public class IntervalTree {
    private class Node {
        long start, end, maxEnd;
        Node left, right;

        Node(long start, long end) {
            this.start = start;
            this.end = end;
            this.maxEnd = end;
        }
    }

    private Node root;

    public void insert(long start, long end) {
        root = insertRec(root, start, end);
    }

    private Node insertRec(Node root, long start, long end) {
        if (root == null) return new Node(start, end);

        long l = root.start;
        if (start < l) {
            root.left = insertRec(root.left, start, end);
        } else {
            root.right = insertRec(root.right, start, end);
        }

        if (root.maxEnd < end) {
            root.maxEnd = end;
        }
        return root;
    }

    public boolean isOverlapping(long start, long end) {
        return searchOverlap(root, start, end);
    }

    private boolean searchOverlap(Node root, long start, long end) {
        if (root == null) return false;

        // Check if the current node overlaps with the requested time
        if (start < root.end && end > root.start) {
            return true; 
        }

        // If left child exists and its max end time is greater than requested start,
        // the overlapping node MAY be in the left subtree.
        if (root.left != null && root.left.maxEnd > start) {
            return searchOverlap(root.left, start, end);
        }

        // Otherwise, search the right subtree
        return searchOverlap(root.right, start, end);
    }
}