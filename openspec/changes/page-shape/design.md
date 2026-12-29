## Decisions
1. Edge detection in `imaging` (plain Kotlin) on a reduced photo (long edge about 800): gradient edges, the page as the dominant bright or distinct quadrilateral (Hough lines or border-following of a segmented region). It returns nothing when unsure; the default outline then stays. It never replaces an outline the user moved.
2. Curves: the top and bottom edge each get optional intermediate points (fractions of the upright photo), interpolated with PCHIP; left and right stay straight. A Coons patch `PageMap` maps the page; with no intermediate points the existing homography is used unchanged. Arc length decides the page proportions.
3. Traced automatically along the detected edge; in the outline view each of these two edges has a middle handle (three points) that the user can drag, and a way to make it straight again.
4. Split: adds a second page using the same photo file, each with its own outline on one half. Photo clean-up keeps a file while any page uses it, so page identity gets its own id (migrating old drafts).
5. Invalid curves (crossing edges, outside the photo) are rejected like invalid corners today.

## As built
- The patch of decision 2 is built in the plane of the four corners and then mapped with the homography, so that a small curve does not change the perspective suddenly.
- A traced edge keeps five points, not three: a bend next to the spine is not symmetric. The one handle in the middle moves the others with it. An edge is made straight by dragging it back or with "Straighten edges".
- Edge detection segments the page by its difference from the colour of the photo's border and requires it to be brighter. Dark pages on light tables get no suggestion.
- The suggestion runs before the page is added instead of updating a stored page.

