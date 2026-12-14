workspace "UrbanMove" "Vista de contexto (C4, nivel 1) de UrbanMove" {

    configuration {
        scope softwaresystem
    }

    model {
        user = person "Usuario" "Busca, reserva y usa bicis y patinetes. Rol USER."
        technician = person "Técnico de mantenimiento" "Retira, recarga, repara y recoloca recursos. Rol MAINTENANCE."
        administrator = person "Administrador" "Sigue el estado del sistema y toma decisiones de operación. Rol ADMIN."

        urbanmove = softwareSystem "UrbanMove" "Alquiler de bicis y patinetes eléctricos: microservicios, eventos, funciones serverless y data lake."

        # Sistemas externos simulados: los pide el enunciado (4.2) y todavía no están en el código.
        vehicles = softwareSystem "Vehículos (simulados)" "Bicis y patinetes que envían batería, posición y kilómetros." "Planificado"
        notificationChannel = softwareSystem "Canal de avisos (simulado)" "Entrega de push, correo o SMS." "Planificado"

        user -> urbanmove "Se registra, reserva y viaja"
        technician -> urbanmove "Mantiene y recoloca la flota"
        administrator -> urbanmove "Consulta indicadores"
        vehicles -> urbanmove "Envía telemetría" "" "Planificado"
        urbanmove -> notificationChannel "Envía avisos" "" "Planificado"
        user -> notificationChannel "Recibe avisos" "" "Planificado"
        technician -> notificationChannel "Recibe avisos" "" "Planificado"
    }

    views {
        systemContext urbanmove "Contexto" "Quién usa UrbanMove y con qué sistemas externos habla." {
            include *
            autoLayout tb
        }

        styles {
            element "Element" {
                color #ffffff
                fontSize 24
            }
            element "Person" {
                shape Person
                background #08427b
            }
            element "Software System" {
                background #1168bd
            }
            element "Planificado" {
                background #ffffff
                color #444444
                stroke #888888
                strokeWidth 4
                border dashed
            }
            relationship "Relationship" {
                color #333333
                style solid
                fontSize 22
            }
            relationship "Planificado" {
                color #888888
                style dashed
            }
        }
    }
}
