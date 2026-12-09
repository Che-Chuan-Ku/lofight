# Shared edge gateway (YARP). Build context = this directory.
FROM mcr.microsoft.com/dotnet/sdk:10.0 AS build
WORKDIR /src
COPY src/Gateway.csproj .
RUN dotnet restore
COPY src/ .
RUN dotnet publish -c Release -o /out --no-restore

FROM mcr.microsoft.com/dotnet/aspnet:10.0
WORKDIR /app
COPY --from=build /out .
# Named volumes inherit this ownership on first use: the gateway (non-root) writes /state, certbot (root) writes the rest.
RUN mkdir -p /state /certs /acme /config/sites && chown $APP_UID /state
# Ports come from GATEWAY_*_PORT (Kestrel is configured in code), not from the image default.
ENV ASPNETCORE_HTTP_PORTS=
USER $APP_UID
EXPOSE 8080 8443
ENTRYPOINT ["dotnet", "Gateway.dll"]
