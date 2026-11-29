# SMBJ usa reflexión en algunos helpers de protocolo.
-keep class com.hierynomus.smbj.** { *; }
-dontwarn com.hierynomus.smbj.**
-dontwarn javax.el.**
-dontwarn java.rmi.UnmarshalException

# Media3 ya publica sus propias reglas de consumidor para las clases que
# instancia por reflexión (FlacExtractor, MidiExtractor). El resto de
# extractores se referencian directamente desde DefaultExtractorsFactory,
# así que no hace falta conservar el paquete completo.
