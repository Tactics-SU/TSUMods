# TSU Roxy Compat — standalone client compatibility addon

The addon contains only its own code, SPI descriptor and Mixin configuration. It does not contain Roxy, Voxy, Acedium, Sodium, Minecraft, their assets, mappings, or any RC2 code or delta. The stock Roxy reader remaps the stock Voxy locally; the addon creates a separate, process-local temporary ZIP from that result and never writes an official input JAR. Do not copy or distribute either temporary ZIP.

Independently authored against pinned build and QA inputs. The optional patch checks the runtime render interfaces, not the dependency versions or JAR digests. Software and names referenced by this addon belong to their respective authors. Roxy, Voxy, Sodium, Acedium and (if used) Iris are obtained separately from their official distributions. This addon is not an upstream release or endorsement.
