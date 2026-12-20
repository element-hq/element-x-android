# Migration from Appyx to Navigation 3

This document explains how we are moving Element X Android from [Appyx](https://bumble-tech.github.io/appyx/) to
[Jetpack Navigation 3](https://developer.android.com/guide/navigation/navigation-3), how Appyx and Navigation 3 code
work together while the migration is in progress, and what is still missing.

> [!NOTE]
> This is a prototype, on the `prototype/nav3-host-node` branch. The APIs described here may still change.

<!--- TOC -->

* [Why we keep our own `Node`](#why-we-keep-our-own-node)
* [The building blocks](#the-building-blocks)
  * [`Node`](#node)
  * [`BuildContext` and bindings](#buildcontext-and-bindings)
  * [Creating nodes with Metro](#creating-nodes-with-metro)
  * [`BaseFlowNode`, `BackStack` and `Overlay`](#baseflownode-backstack-and-overlay)
  * [Child attachment](#child-attachment)
* [Mixing Appyx and Navigation 3](#mixing-appyx-and-navigation-3)
  * [A Navigation 3 node inside an Appyx parent: `AppyxHostNode`](#a-navigation-3-node-inside-an-appyx-parent-appyxhostnode)
  * [An Appyx node inside a Navigation 3 flow: `AppyxChildNode`](#an-appyx-node-inside-a-navigation-3-flow-appyxchildnode)
  * [Which one to use](#which-one-to-use)
* [Migrating a feature step by step](#migrating-a-feature-step-by-step)
  * [1. Leaf nodes](#1-leaf-nodes)
  * [2. Flow nodes](#2-flow-nodes)
  * [3. Entry points](#3-entry-points)
  * [4. Children that are still Appyx nodes](#4-children-that-are-still-appyx-nodes)
  * [5. Tests](#5-tests)
  * [6. Check](#6-check)
* [API equivalence](#api-equivalence)
* [Migrated features](#migrated-features)
* [Current limitations](#current-limitations)
  * [Missing features](#missing-features)
  * [Behaviour differences](#behaviour-differences)
  * [Interoperability](#interoperability)
  * [Tooling and tests](#tooling-and-tests)

<!--- END -->

## Why we keep our own `Node`

Navigation 3 only gives us a back stack of keys and a `NavDisplay` that renders them. It has no node tree, so out of
the box nothing would check at build time that every screen's dependencies are bound.

Today that check comes from `@ContributesNode`: each Appyx node is created by a Metro assisted factory contributed to
a graph, so a missing dependency is a `[Metro/MissingBinding]` compile error. To keep it, and to keep code changes
small, we keep a `Node` class of our own, with the same shape as the Appyx one, and run it on top of Navigation 3:

- nodes are still annotated with `@ContributesNode` and created with `createNode<FooNode>()`;
- flow nodes still have a `backstack`, an `overlay` and a `resolve()` function with an exhaustive `when`;
- presenters, views, states and events don't change at all.

All the code lives in `libraries/architecture/src/main/kotlin/io/element/android/libraries/architecture/nav3/`.

## The building blocks

### `Node`

`io.element.android.libraries.architecture.nav3.Node` is a `LifecycleOwner` with a `@Composable View(modifier)`.

| Member | What it does |
| :--- | :--- |
| `View(modifier)` | Renders the node. |
| `plugins` | The plugins given when creating the node: inputs, callbacks... `inputs<I>()`, `callback<I>()` and `plugins<P>()` work like the Appyx ones. |
| `navigateUp()` | Asks the parent to go back: a flow hides its overlay or pops its back stack, and if it can't, asks its own parent. |
| `saveInstanceState()` | Override it to save state across process death. It's given back in `buildContext.savedState`. |
| `lifecycle` | Driven by the parent. RESUMED when the node is on screen and on top, CREATED when it's in the back stack but not displayed. |

`Plugin` and `NodeInputs` are aliases of the Appyx ones while we migrate, so the `Callback` and `Params` types in
feature `api` modules work for both kinds of node.

### `BuildContext` and bindings

```kotlin
class BuildContext(
    val parent: BindingsProvider?,
    val savedState: Bundle?,
    val onNavigateUp: () -> Unit,
    val appyxHost: AppyxHostNode? = null,
)
```

Nodes find their Metro graph like Appyx nodes do: `bindings<T>()` looks at the node's own graph (if it implements
`DependencyInjectionGraphOwner`), then asks `buildContext.parent`, up to the root. When the root of a Navigation 3
subtree is hosted in Appyx, the lookup continues in the Appyx tree (see [`AppyxHostNode`](#a-navigation-3-node-inside-an-appyx-parent-appyxhostnode)).

You never create a `BuildContext` yourself: `BaseFlowNode` and `AppyxHostNode` do it.

### Creating nodes with Metro

Nodes are declared exactly like Appyx ones:

```kotlin
@ContributesNode(RoomScope::class)
@AssistedInject
class FooNode(
    @Assisted buildContext: BuildContext,
    @Assisted plugins: List<Plugin>,
    presenter: FooPresenter,
) : Node(buildContext, plugins)
```

The `@ContributesNode` processor (`codegen/`) checks whether the class extends the nav3 `Node`. If it does, it
generates a nav3 `AssistedNodeFactory` contributed into the `nav3NodeFactories()` multibinding, using the nav3
`NodeKey`. Otherwise it generates the Appyx one, as before.

The nav3 `NodeFactoriesBindings` is a supertype of the Appyx `NodeFactoriesBindings`, so every graph that could
create Appyx nodes can also create nav3 nodes without any change.

`createNode<FooNode>(buildContext, plugins)` finds the factory through the bindings, like the Appyx version.

### `BaseFlowNode`, `BackStack` and `Overlay`

`io.element.android.libraries.architecture.nav3.BaseFlowNode<NavTarget>` replaces the Appyx `BaseFlowNode`:

```kotlin
@ContributesNode(SessionScope::class)
@AssistedInject
class FooFlowNode(
    @Assisted buildContext: BuildContext,
    @Assisted plugins: List<Plugin>,
) : BaseFlowNode<FooFlowNode.NavTarget>(
    initialElement = NavTarget.Root,
    buildContext = buildContext,
    plugins = plugins,
) {
    sealed interface NavTarget : Parcelable {
        @Parcelize data object Root : NavTarget
        @Parcelize data class Details(val id: String) : NavTarget
    }

    override fun resolve(navTarget: NavTarget, buildContext: BuildContext): Node {
        return when (navTarget) {
            NavTarget.Root -> createNode<RootNode>(buildContext, listOf(callback))
            is NavTarget.Details -> createNode<DetailsNode>(buildContext, listOf(DetailsNode.Inputs(navTarget.id)))
        }
    }

    @Composable
    override fun View(modifier: Modifier) {
        BackstackView(modifier)
    }
}
```

- **`backstack`** has the same operations as the Appyx one: `push`, `pop`, `replace`, `newRoot`, `singleTop`, plus
  `entries` and `activeElement`. `pop()` never removes the root and returns `false` instead. Each entry has a unique id,
  so the same target can be in the stack several times.
- **`overlay`** is a single target shown full screen on top of the back stack, like Appyx's `Overlay`: `show(target)`,
  `hide()`, `isShown`.
- **`BackstackView(modifier, overlayTransition)`** renders both with one `NavDisplay`. `OverlayTransition.Default`
  fades the overlay in and out, `OverlayTransition.None` has no animation.
- **Back**: the system back button and `navigateUp()` from a child hide the overlay first, then pop the back stack, then
  ask this node's parent.
- **Children** are created as soon as their target is added (once the flow node is created), kept while their target
  is in the back stack or the overlay, and destroyed when it's removed. A child still on screen is destroyed after its
  exit animation.
- **Saved state**: the back stack, the overlay and the state of every child are saved in `saveInstanceState()` and
  restored when the flow is recreated.

### Child attachment

Because children are created as soon as their target is added, these work even when nothing is on screen (in the
background, or when handling a deep link). They mirror the Appyx APIs:

| API | What it does |
| :--- | :--- |
| `children: StateFlow<List<Child<NavTarget>>>` | The current children, back stack first, overlay last. |
| `attachChild<N>(timeoutMillis) { backstack.push(...) }` | Runs the action and returns the last child of type `N`. Fails after the timeout (400 ms by default) if there is none. |
| `waitForChildAttached<N>()` | Suspends until there is a child of type `N`. No timeout. |
| `waitForChildAttached<N> { navTarget -> ... }` | Suspends until the last child whose target matches is of type `N`. Replaces the `ParentNode.waitForChildAttached(predicate)` extension. |
| `waitForNavTargetAttached { navTarget -> ... }` | Suspends until a child matches the target. |
| `whenChildAttached { lifecycle, node: FooNode -> }` | Called for every current and future child of that type. |
| `whenChildrenAttached { lifecycle, a: FooNode, b: BarNode -> }` | Called once for every pair of children of these types. |

The `lifecycle` given to the callbacks is the lowest of the flow's and the children's lifecycles, so a coroutine
launched in `lifecycle.coroutineScope` stops when either is destroyed. Callbacks are removed when the flow is destroyed.

Navigating from inside a callback, or from `resolve()`, is allowed: it's handled once the current change is done.

## Mixing Appyx and Navigation 3

The app is migrated feature by feature, so both kinds of node must be able to live in the same tree, in both
directions.

```
RootFlowNode (Appyx)
└── LoggedInFlowNode (Appyx)
    └── AppyxHostNode                     <- Appyx node hosting a nav3 node
        └── StartChatFlowNode (nav3)
            ├── StartChatNode (nav3)
            └── AppyxChildNode            <- nav3 node hosting an Appyx node
                └── CreateRoomFlowNode (Appyx)
```

### A Navigation 3 node inside an Appyx parent: `AppyxHostNode`

Use it when an Appyx parent (usually through a feature's entry point) needs a nav3 node:

```kotlin
@ContributesBinding(SessionScope::class)
class DefaultFooEntryPoint : FooEntryPoint {
    override fun createNode(parentNode: Node, buildContext: BuildContext, callback: FooEntryPoint.Callback): Node {
        // parentNode and buildContext are the Appyx ones
        return parentNode.createHostedNode<FooFlowNode>(buildContext, listOf(callback))
    }
}
```

`AppyxHostNode` is an Appyx `ParentNode` with no children of its own. It:

- creates the nav3 node with `createNode`, looking up bindings in the Appyx tree from `parentNode`, so the nav3 node
  sees the same graph its Appyx parent would;
- makes the nav3 node's lifecycle follow its own;
- saves the nav3 node's state in its Appyx saved state map;
- routes `navigateUp()` from the nav3 node to Appyx's `navigateUp()`;
- renders the nav3 node's `View`.

The Appyx parent sees an `AppyxHostNode` as its child, not the nav3 node. If it needs the nav3 node, use
`hostedNode`:

```kotlin
val node = waitForChildAttached<AppyxHostNode>().hostedNode as ChangeRolesNode
```

The feature's public API (`FooEntryPoint` returning an Appyx `Node`) doesn't change, so callers don't need to know
the feature was migrated.

### An Appyx node inside a Navigation 3 flow: `AppyxChildNode`

Use it when a nav3 flow navigates to a feature that is still an Appyx node:

```kotlin
NavTarget.NewRoom -> {
    // The create room flow is still an Appyx flow
    createAppyxChild(buildContext) { parentNode, appyxBuildContext ->
        createRoomEntryPoint
            .builder(parentNode = parentNode, buildContext = appyxBuildContext, callback = callback)
            .setIsSpace(false)
            .build()
    }
}
```

The lambda receives an Appyx parent node and an Appyx `BuildContext` to give to the Appyx entry point. Behind them,
`AppyxChildNode` creates a private Appyx bridge node that:

- is attached to the closest `AppyxHostNode` above, so the Appyx tree stays connected;
- exposes the graphs of the nav3 nodes between it and that host, so bindings resolve as if the Appyx node were a
  direct child of the nav3 flow;
- sends Appyx up navigation (when the Appyx child can't go back any further) to the nav3 `navigateUp()`.

`AppyxChildNode` also mirrors its lifecycle onto the Appyx node and saves its Appyx state in a `Bundle`. The Appyx
node is available as `appyxNode`.

`AppyxChildNode` only works inside a nav3 tree that is itself hosted by an `AppyxHostNode`, which is always the case
until the root is migrated.

### Which one to use

| You are migrating... | Its parent is... | Its children are... | Use |
| :--- | :--- | :--- | :--- |
| A leaf node | Appyx | - | `createHostedNode` in the parent or entry point. |
| A leaf node | nav3 | - | Nothing, `createNode`. |
| A flow node | Appyx | nav3 | `createHostedNode` in the entry point, `createNode` in `resolve()`. |
| A flow node | Appyx | Some still Appyx | `createHostedNode` in the entry point, `createAppyxChild` for those children. |

The cheapest order is bottom-up: migrate the leaves of a feature and its flow node together, and keep the entry point
returning an Appyx node through `createHostedNode`.

## Migrating a feature step by step

### 1. Leaf nodes

In each node, replace the Appyx imports with the nav3 ones:

| Before | After |
| :--- | :--- |
| `com.bumble.appyx.core.modality.BuildContext` | `io.element.android.libraries.architecture.nav3.BuildContext` |
| `com.bumble.appyx.core.node.Node` | `io.element.android.libraries.architecture.nav3.Node` |
| `com.bumble.appyx.core.plugin.Plugin` | `io.element.android.libraries.architecture.nav3.Plugin` |
| `io.element.android.libraries.architecture.inputs` | `io.element.android.libraries.architecture.nav3.inputs` |
| `io.element.android.libraries.architecture.callback` | `io.element.android.libraries.architecture.nav3.callback` |
| `io.element.android.libraries.architecture.createNode` | `io.element.android.libraries.architecture.nav3.createNode` |

Then:

- Move the code from `onBuilt()` to an `init` block. Nav3 nodes have no `onBuilt()`.
- `lifecycle.subscribe(onResume = ...)` and `launchMolecule { }` keep working: they only need a `LifecycleOwner`.
- Replace Appyx `plugins<T>()` calls with the nav3 `plugins<T>()`.

### 2. Flow nodes

- Extend the nav3 `BaseFlowNode` and replace the `backstack = BackStack(initialElement, savedStateMap)` argument with
  `initialElement = ...`.
- Remove the `com.bumble.appyx.navmodel.backstack.operation.*` imports: `push`, `pop`... are now methods.
- Replace `BackstackWithOverlayBox`, `OverlayView` and other Appyx views with `BackstackView(modifier)`. Pass
  `OverlayTransition.None` if the overlay had no animation.
- Replace `Overlay` operations (`overlay.show(...)`, `overlay.hide()`) with the nav3 ones; they have the same names.
- Navigators that take an Appyx `BackStack` or `Overlay` should take the nav3 ones instead.
- `whenChildAttached`, `waitForChildAttached` and `attachChild` keep the same names. Remove the
  `io.element.android.libraries.architecture.waitForChildAttached` import.

### 3. Entry points

In the `Default...EntryPoint`, replace `parentNode.createNode<FooFlowNode>(...)` with
`parentNode.createHostedNode<FooFlowNode>(...)`, from `io.element.android.libraries.architecture.nav3`. The
public API stays the same.

If an entry point was only used by flows that are now nav3, the nav3 flow can call `createNode` on the target node
directly and skip the entry point (as `MediaGalleryFlowNode` does with `MediaViewerNode`).

### 4. Children that are still Appyx nodes

In `resolve()`, wrap them with `createAppyxChild(buildContext) { parentNode, appyxBuildContext -> ... }`, and call
the Appyx entry point inside the lambda.

### 5. Tests

- Entry point tests: the returned node is an `AppyxHostNode`. Use `TestHostParentNode` from `tests/testutils` as the
  Appyx parent and `hostedNode()` to get the nav3 node.
- Flow node tests: create the flow with a `BuildContext(parent = null, savedState = null, onNavigateUp = {})` and drive
  its lifecycle with `updateLifecycleState(...)`. See `BaseFlowNodeTest` for examples. There is no nav3 equivalent of
  the Appyx testing helpers yet.

### 6. Check

- `./gradlew :app:assembleGplayDebug` checks that every dependency is bound.
- `./gradlew ktlintFormat detekt` and the module's unit tests.
- In the app, check navigation, the system back button, the toolbar back button, and process death (Developer options
  › Don't keep activities, or `adb shell am kill`).

## API equivalence

| Appyx | Navigation 3 prototype |
| :--- | :--- |
| `Node` | `nav3.Node` |
| `ParentNode` / `BaseFlowNode` | `nav3.BaseFlowNode` |
| `BackStack` | `nav3.BackStack` (owned by `BaseFlowNode`) |
| `Overlay` | `nav3.Overlay` (owned by `BaseFlowNode`) |
| `BackstackView()` / `BackstackWithOverlayBox()` | `BackstackView(modifier, overlayTransition)` |
| `onBuilt()` | `init { }` |
| `buildContext.savedStateMap` | `buildContext.savedState` (a `Bundle`) |
| `onSaveInstanceState(state)` | `override fun saveInstanceState(): Bundle` |
| `navigateUp()` | `navigateUp()` |
| `children` | `children` (a list of target and node) |
| `attachChild`, `waitForChildAttached`, `whenChildAttached`, `whenChildrenAttached` | Same names, on `nav3.BaseFlowNode` |
| `PermanentNavModel` + `Children` | Not available yet |
| `node(buildContext) { }` | Not available yet |

## Migrated features

| Feature | Nodes | Integration |
| :--- | :--- | :--- |
| Open source licenses | `DependenciesFlowNode`, `DependencyLicensesListNode`, `DependenciesDetailsNode` | Hosted by `createHostedNode`. |
| Media gallery and viewer | `MediaGalleryFlowNode`, `MediaGalleryNode`, `MediaViewerNode` | Hosted by `createHostedNode`. The viewer is shown in the flow's overlay. |
| Start chat | `StartChatFlowNode`, `StartChatNode`, `JoinRoomByAddressNode` | Hosted by `createHostedNode`. Create room is still Appyx, through `createAppyxChild`. |
| Roles and permissions | `RolesAndPermissionsFlowNode`, `RolesAndPermissionsNode`, `ChangeRolesNode`, `ChangeRoomPermissionsNode` | Hosted by `createHostedNode`. `ChangeRoomMemberRolesRootNode` is still Appyx and hosts `ChangeRolesNode`. Uses `whenChildAttached`. |

That's 13 of about 150 nodes.

## Current limitations

### Missing features

- **`PermanentNavModel` and `Children`** (12 files). Nodes that always show the same set of children, such as
  `ChangeRoomMemberRolesRootNode`, have no nav3 equivalent and must stay Appyx.
- **Custom `Children` composables** (8 files) and the Appyx `node(buildContext) { }` builder (11 files).
- **Custom transition handlers** (14 files). `BackstackView` uses the default `NavDisplay` transitions, and the overlay
  only supports one enter and one exit transition.
- **Overlay animation during predictive back.** The overlay doesn't follow the back gesture, it only animates out once
  back is committed.
- **Observing the back stack.** 18 files read `backstack.elements` or `activeElement` as a flow. The nav3 `BackStack`
  exposes Compose state (`entries`, `activeElement`) and the flow node exposes `children`, but there is no direct
  replacement for the Appyx `elements` flow.
- **Appyx plugins with behaviour** (3 files), i.e. plugins reacting to Appyx node events (`NodeAware`,
  `NodeReadyObserver`...). Nav3 nodes accept plugins only as a way to pass inputs and callbacks, and never call them.
- **The root.** `MainNode`, `RootFlowNode` and the integration point with the activity are still Appyx, so every nav3
  tree is hosted by an `AppyxHostNode`. A nav3 root and its own activity integration are needed to remove Appyx.
- **`DebugNavState`** and other Appyx debugging tools don't see inside nav3 trees.
- **`childKeepMode`.** All children in the back stack are kept alive (the Appyx default). There is no option to
  suspend children that are not displayed.

### Behaviour differences

- **STARTED under an overlay.** Navigation 3 caps the scene under an overlay at STARTED, while Appyx kept it RESUMED.
  Code that only works when RESUMED (analytics `onResume`, for example) behaves differently when an overlay is shown.
- **Children are only CREATED until displayed.** A child created by `attachChild` while nothing is on screen stays
  CREATED until it's composed. Appyx behaves the same way, but code that waits for STARTED or RESUMED will wait.
- **`attachChild` timeout.** It's 400 ms like in Appyx, but nav3 children are created synchronously, so the timeout
  only matters if the action itself is asynchronous.
- **Process death in room flows** always restores to the timeline. This is the existing behaviour for Appyx flows too,
  but it means restoration of nav3 flows inside a room was not checked in the app.

### Interoperability

- **Parents see the adapters, not the nodes.** An Appyx parent sees an `AppyxHostNode` and a nav3 parent sees an
  `AppyxChildNode`. Code using `waitForChildAttached<FooNode>()` or `whenChildAttached` across the boundary must wait
  for the adapter and use `hostedNode` or `appyxNode`.
- **Back handling across nested back stacks.** An Appyx flow inside a nav3 flow (through `AppyxChildNode`) registers
  its own back handlers. Their priority relative to `NavDisplay`'s was only checked for create room, not in general.
- **Saved state of Appyx children.** `AppyxChildNode` saves its Appyx node with `SaverScope { true }`, so it doesn't
  check that every value can be stored in a `Bundle`. A non-parcelable value would only fail at save time.
- **`AppyxChildNode` needs an `AppyxHostNode` above it.** This will stop being true once the root is migrated, and
  `AppyxChildNode` will then need its own way to integrate Appyx.
- **Two `NodeFactoriesBindings`.** Fakes of graph interfaces in tests must implement `nav3NodeFactories()` too
  (`FakeNodeFactoriesBindings` does it).

### Tooling and tests

- **No nav3 flow testing helpers.** About 30 test files use Appyx testing tools (`TestParentNode`, `NodeTestHelper`...).
  `BaseFlowNodeTest` drives nodes by hand; a reusable harness would make flow tests easier.
- **Codegen requires the two assisted parameters.** A nav3 node must take exactly `@Assisted buildContext` and
  `@Assisted plugins`, like Appyx nodes.
- **No migration script.** Migrating a node is mostly import rewrites; a script or an IDE refactoring would make it
  much faster for the remaining nodes.
- **Screenshot tests** are not affected (views don't change), but nothing covers the nav3 transitions.
