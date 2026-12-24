# Nexus: a commons for connection, computation, and learning

**Free connectivity. Shared intelligence. More room to learn, make, and be.**

Nexus starts from a simple proposition: access to knowledge, communication, and creative tools should not depend entirely on a person's ability to pay. Its long-term ambition is a world where the basic substrate for learning and making—connectivity, useful computation, and shared knowledge—is treated as a commons: open to participate in, locally adaptable, and governed with the people who depend on it.

This is a direction, not a claim that one app can abolish money or make infrastructure costless. Radios, devices, electricity, maintenance, and internet uplinks remain real constraints. The project explores ways to lower access barriers through local-first software, open-weight models, community-hosted connectivity, reused hardware, and voluntary sharing—without pretending those costs disappear.

## A recursive learning network

Nexus is designed as a distributed learning system with a bounded feedback loop:

1. **Sense and receive:** a device accepts a prompt, an imported learning resource, or explicitly enabled local inputs.
2. **Prepare before inference:** a pre-recursion stage can normalize context, solve supported math deterministically, retrieve relevant memories, estimate resource limits, and set a maximum reasoning depth.
3. **Reason locally:** a compatible on-device model handles the request when the device has the required model files and compute capacity. Specialist roles can divide work.
4. **Evaluate and remember:** a post-response stage checks for empty or unusable output, records useful context, and adjusts later-turn settings based on observed performance and feedback.
5. **Share selectively:** nearby nodes can exchange supported messages or relay queued notes when their owners opt in.

This is *recursive adaptation of context and runtime behavior*, not recursive self-training of model weights. The distinction matters: memories and tuning state can evolve across turns while model parameters remain unchanged.

### What already adapts in the app

The current app updates its local state through ordinary use:

- After a valid exchange, it can evolve a contextual engram from the user's prompt and the model's reply; unusable or empty replies are excluded.
- Recalled engrams gain salience, allowing repeatedly useful context to become easier to retrieve.
- The self-tuning profile can respond to measured generation speed and available RAM, adjusting runtime settings such as context and output budgets.
- 👍/👎 feedback changes the app's local tuning and inference posture for later turns.

These are real in-app feedback loops, not just a roadmap. They adapt saved context and inference behavior; they do not automatically modify model weights, replace the installed APK, or edit the source code without an explicit user-driven build and install.

## From personal devices to community substrate

The network can grow incrementally: one offline-capable phone is useful on its own; a library, school, or neighborhood hub can add a shared local network; multiple hubs can exchange selected resources when an internet route is available. Local Wi-Fi can connect nearby devices, while mesh messaging can help move information across intermittent links. Neither feature magically creates an internet uplink, and each community decides what it shares and how it is maintained.

Over time, a community substrate could combine:

- **Local compute:** small, efficient models run on devices or community-owned machines, reducing dependence on metered cloud inference.
- **Open learning resources:** downloadable lessons, reference material, and tools that remain useful when disconnected.
- **Resilient communication:** store-and-forward delivery across nodes that come and go, with clear limits on reach and delivery guarantees.
- **Shared stewardship:** transparent costs, opt-in contribution, repairable infrastructure, and no requirement to trade personal data for basic access.

The goal is not to replace every centralized service. It is to give people practical alternatives and more control over the tools they use.

## A possible sensory and recursion architecture

Future systems might coordinate multiple sensors and model roles through an explicit pipeline:

```text
Opt-in inputs
  → local signal processing
  → pre-recursion context and resource checks
  → bounded specialist inference
  → post-turn evaluation and memory update
  → optional, user-approved mesh sharing
```

The app already has microphone-based voice input and an acoustic modem that sends short messages as sound between devices. A future community learning station could go further and use a **microphone array** to improve speech pickup in a noisy room through beamforming. Array beamforming is not currently implemented; it would require compatible multi-microphone hardware and deliberate consent. A privacy-preserving implementation should process audio locally where possible, expose recording state clearly, avoid retaining raw audio by default, and never treat ambient capture as permission to monitor people.

The current app already contains local model inference, a pre/post recursive turn pipeline, persistent contextual memory, offline math, microphone-based voice and acoustic messaging, and nearby-device networking. A multi-node learning fabric remains a broader direction; individual mesh features have platform and range limits.

## Principles for building toward it

- **Freedom through usable choices:** keep core functions available without a subscription or a single cloud provider.
- **Honest boundaries:** label what works offline, what needs an uplink, and what depends on hardware, permissions, or a model download.
- **Privacy by locality:** keep sensitive work on the user's device when practical; make collection and sharing explicit.
- **Bounded autonomy:** recursion has depth, resource, and permission limits; the system should explain what it changed and allow users to undo or clear it.
- **Community before extraction:** optimize for shared capability and local stewardship rather than attention capture or personal-data monetization.
- **Evidence over mystique:** describe engineering mechanisms in testable terms and separate implemented behavior from hypotheses and future plans.

Nexus will not make freedom automatic. It can help make the underlying tools more accessible, understandable, and shareable—so more people have room to learn, create, connect, and be.
